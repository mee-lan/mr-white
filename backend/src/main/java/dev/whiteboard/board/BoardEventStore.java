package dev.whiteboard.board;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

import dev.whiteboard.operations.OperationalMetrics;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Repository
class BoardEventStore {

    static final int CATCH_UP_PAGE_SIZE = 100;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher publisher;
    private final BoardWriteLimits limits;
    private final OperationalMetrics metrics;

    BoardEventStore(JdbcTemplate jdbc, ApplicationEventPublisher publisher, BoardWriteLimits limits, OperationalMetrics metrics) {
        this.metrics = metrics;
        this.jdbc = jdbc;
        this.publisher = publisher;
        this.limits = limits;
    }

    @Transactional
    public OptionalLong appendStroke(UUID boardId, String username, String payload) {
        return appendStroke(boardId, username, payload, null);
    }

    @Transactional
    public OptionalLong appendStroke(UUID boardId, String username, String payload, UUID requestKey) {
        return appendEvent(boardId, username, BoardEvent.STROKE_ADDED, payload, requestKey);
    }

    @Transactional
    public OptionalLong appendClear(UUID boardId, String username, UUID requestKey) {
        return appendEvent(boardId, username, BoardEvent.BOARD_CLEARED, "{}", requestKey);
    }

    @Transactional
    public OptionalLong appendShapeEdit(UUID boardId, String username, String type, JsonNode payload, UUID requestKey) {
        return appendEvent(boardId, username, type, payload.toString(), requestKey);
    }

    @Transactional
    public OptionalLong compensate(UUID boardId, String username, boolean redo, UUID requestKey) {
        String type = redo ? BoardEvent.ACTION_REDONE : BoardEvent.ACTION_UNDONE;
        // The command has no body. Retry identity uses its direction; the server supplies the recorded result.
        return appendEvent(boardId, username, type, null, requestKey);
    }

    private BoardUndoHistory undoHistory(UUID boardId, String username) {
        BoardUndoHistory history = new BoardUndoHistory();
        jdbc.query("""
                SELECT event.sequence, event.event_type, event.schema_version, event.payload::text,
                    event.sequence > COALESCE(board.forked_at_sequence, 0)
                        AND account.username = ? AS mine
                FROM whiteboard.boards board
                JOIN whiteboard.board_events event ON event.board_id = board.id
                LEFT JOIN whiteboard.accounts account ON account.id = COALESCE(event.actor_account_id, event.request_account_id)
                WHERE board.id = ? AND event.sequence > COALESCE((
                    SELECT MAX(sequence) FROM whiteboard.board_events
                    WHERE board_id = board.id AND event_type = 'BoardCleared'
                ), 0)
                ORDER BY event.sequence
                """, row -> {
            history.apply(row.getLong("sequence"), row.getString("event_type"), row.getInt("schema_version"),
                    JSON.readTree(row.getString("payload")), row.getBoolean("mine"));
        }, username, boardId);
        return history;
    }

    Optional<ActivityPage> activity(UUID boardId, String username, Long before) {
        return jdbc.query("""
                SELECT membership.role, page.sequence, page.event_type, page.target_sequence,
                    page.inherited, page.recorded_at, page.actor
                FROM whiteboard.boards board
                LEFT JOIN whiteboard.board_memberships membership ON membership.board_id = board.id
                    AND membership.account_id = (SELECT id FROM whiteboard.accounts WHERE username = ?)
                LEFT JOIN LATERAL (
                    SELECT event.sequence, event.event_type,
                        CASE WHEN event.schema_version = 3 THEN (event.payload->>'targetSequence')::bigint END AS target_sequence,
                        event.sequence <= COALESCE(board.forked_at_sequence, 0) AS inherited,
                        CASE WHEN event.sequence > COALESCE(board.forked_at_sequence, 0) THEN event.recorded_at END AS recorded_at,
                        CASE WHEN event.sequence > COALESCE(board.forked_at_sequence, 0) THEN actor.username END AS actor
                    FROM whiteboard.board_events event
                    LEFT JOIN whiteboard.accounts actor ON actor.id = COALESCE(event.actor_account_id, event.request_account_id)
                    WHERE event.board_id = membership.board_id AND event.sequence < COALESCE(?, board.last_sequence + 1)
                    ORDER BY event.sequence DESC LIMIT 51
                ) page ON true
                WHERE board.id = ?
                ORDER BY page.sequence DESC
                """, rows -> {
            if (!rows.next()) {
                return Optional.empty();
            }
            String role = rows.getString("role");
            List<ActivityEntry> entries = new ArrayList<>();
            do {
                long sequence = rows.getLong("sequence");
                if (sequence > 0) {
                    entries.add(new ActivityEntry(sequence, rows.getString("event_type"), rows.getString("actor"),
                            rows.getObject("recorded_at", OffsetDateTime.class), rows.getBoolean("inherited"),
                            rows.getObject("target_sequence", Long.class)));
                }
            } while (rows.next());
            Long next = entries.size() == 51 ? entries.get(49).sequence() : null;
            return Optional.of(new ActivityPage(role, List.copyOf(entries.subList(0, Math.min(50, entries.size()))), next));
        }, username, before, boardId);
    }

    record ActivityEntry(long sequence, String type, String actor, OffsetDateTime recordedAt,
            boolean inherited, Long targetSequence) { }

    record ActivityPage(String role, List<ActivityEntry> entries, Long nextBeforeSequence) { }

    private OptionalLong appendEvent(UUID boardId, String username, String type, String payload, UUID requestKey) {
        // Order capability checks and saves against concurrent membership changes on this board.
        if (!BoardLock.acquire(jdbc, boardId)) {
            throw new EmptyResultDataAccessException(1);
        }
        boolean canWrite = Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM whiteboard.board_memberships
                    WHERE board_id = ? AND account_id = (SELECT id FROM whiteboard.accounts WHERE username = ?)
                        AND role IN ('OWNER', 'EDITOR'))
                """, Boolean.class, boardId, username));
        if (!canWrite) {
            return OptionalLong.empty();
        }

        if (requestKey != null) {
            OptionalLong prior = findPriorEvent(boardId, username, requestKey, type, payload);
            if (prior.isPresent()) {
                metrics.retried();
                return prior;
            }
        }

        limits.admit(boardId, username);

        int version = BoardEvent.versionFor(type);
        if (version == 3) {
            payload = undoHistory(boardId, username).compensation(BoardEvent.ACTION_REDONE.equals(type), JSON).toString();
        } else if (version == 2) {
            validateShapeEdit(boardId, username, type, JSON.readTree(payload));
        }

        long sequence = jdbc.queryForObject("""
                UPDATE whiteboard.boards SET last_sequence = last_sequence + 1
                WHERE id = ? RETURNING last_sequence
                """, Long.class, boardId);
        jdbc.update("""
                INSERT INTO whiteboard.board_events
                    (board_id, sequence, event_type, payload, request_account_id, request_key,
                     schema_version, actor_account_id, recorded_at)
                VALUES (?, ?, ?, CAST(? AS jsonb), (SELECT id FROM whiteboard.accounts WHERE username = ?), ?,
                        ?, (SELECT id FROM whiteboard.accounts WHERE username = ?), clock_timestamp())
                """, boardId, sequence, type, payload, requestKey == null ? null : username, requestKey, version, username);
        publisher.publishEvent(new BoardEvent(boardId, sequence, type, payload, version));
        return OptionalLong.of(sequence);
    }

    private void validateShapeEdit(UUID boardId, String username, String type, JsonNode payload) {
        String id = payload.path("id").asString();
        if (BoardEvent.SHAPE_CREATED.equals(type)) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM whiteboard.board_events
                        WHERE board_id = ? AND event_type = 'ShapeCreated' AND payload->>'id' = ?)
                    """, Boolean.class, boardId, id))) {
                throw new ShapeConflictException("Object ID was already used");
            }
            return;
        }

        var board = findBoardStrokes(boardId, username, null).orElseThrow();
        try {
            board.drawing().apply(0, type, BoardEvent.versionFor(type), payload);
        } catch (IllegalArgumentException exception) {
            throw new ShapeConflictException(exception.getMessage());
        }
    }

    private OptionalLong findPriorEvent(UUID boardId, String username, UUID requestKey, String type, String payload) {
        return jdbc.query("""
                SELECT sequence, event_type = ? AND (? OR payload = CAST(? AS jsonb)) AS same_event
                FROM whiteboard.board_events
                WHERE board_id = ? AND request_account_id = (SELECT id FROM whiteboard.accounts WHERE username = ?) AND request_key = ?
                """, rows -> {
            if (!rows.next()) {
                return OptionalLong.empty();
            }
            if (!rows.getBoolean("same_event")) {
                throw new EventKeyConflictException();
            }
            return OptionalLong.of(rows.getLong("sequence"));
        }, type, payload == null, payload, boardId, username, requestKey);
    }

    Optional<EventPage> findEventsAfter(UUID boardId, String username, long afterSequence) {
        // The membership, head, and events all come from one PostgreSQL statement snapshot.
        return jdbc.query("""
                SELECT membership.role, board.last_sequence AS head_sequence,
                    page.sequence, page.event_type, page.schema_version, page.payload::text AS payload
                FROM whiteboard.boards board
                LEFT JOIN whiteboard.board_memberships membership
                    ON membership.board_id = board.id AND membership.account_id = (SELECT id FROM whiteboard.accounts WHERE username = ?)
                LEFT JOIN LATERAL (
                    SELECT sequence, event_type, schema_version, payload
                    FROM whiteboard.board_events
                    WHERE board_id = membership.board_id AND sequence > ? AND sequence <= board.last_sequence
                    ORDER BY sequence
                    LIMIT ?
                ) page ON true
                WHERE board.id = ?
                ORDER BY page.sequence
                """, rows -> {
            if (!rows.next()) {
                return Optional.empty();
            }
            String role = rows.getString("role");
            long head = rows.getLong("head_sequence");
            List<BoardEvent> page = new ArrayList<>();
            do {
                Long sequence = rows.getObject("sequence", Long.class);
                if (sequence != null) {
                    page.add(new BoardEvent(boardId, sequence, rows.getString("event_type"), rows.getString("payload"),
                            rows.getInt("schema_version")));
                }
            } while (rows.next());
            return Optional.of(new EventPage(role, head, List.copyOf(page)));
        }, username, afterSequence, CATCH_UP_PAGE_SIZE, boardId);
    }

    record EventPage(String role, long headSequence, List<BoardEvent> events) {
    }

    public Optional<BoardRead> findBoardStrokes(UUID boardId, String username, Long atSequence) {
        return read(boardId, username, atSequence, false);
    }

    Optional<BoardRead> readForSnapshot(UUID boardId, long cutoff) {
        return read(boardId, null, cutoff, true);
    }

    private Optional<BoardRead> read(UUID boardId, String username, Long atSequence, boolean forSnapshot) {
        long started = System.nanoTime();
        boolean success = false;
        try {
            var result = readDrawing(boardId, username, atSequence, forSnapshot);
            result.filter(board -> board.role() != null).ifPresent(board -> metrics.replayed(board.eventSequences().size()));
            success = true;
            return result;
        } finally {
            metrics.finished(OperationalMetrics.Operation.REPLAY, started, success);
        }
    }

    private Optional<BoardRead> readDrawing(UUID boardId, String username, Long atSequence, boolean forSnapshot) {
        return jdbc.query("""
                SELECT membership.role, %s AS board_name, board.last_sequence AS head_sequence, cutoff.sequence AS displayed_sequence,
                    COALESCE(snapshot.sequence, 0) AS snapshot_sequence, clears.sequences AS clear_sequences,
                    parent_membership.board_id AS readable_parent_id,
                    CASE WHEN parent_membership.board_id IS NOT NULL THEN board.forked_at_sequence END AS forked_at,
                    replay.event_sequence, replay.event_type, replay.schema_version, replay.payload::text AS payload
                FROM whiteboard.boards board
                CROSS JOIN LATERAL (
                    SELECT COALESCE(?, board.last_sequence) AS sequence
                ) cutoff
                LEFT JOIN LATERAL (
                    SELECT board_id, account_id, role FROM whiteboard.board_memberships
                    WHERE board_id = board.id AND account_id = (SELECT id FROM whiteboard.accounts WHERE username = ?)
                    UNION ALL SELECT board.id, NULL::uuid, 'OWNER' WHERE ?
                ) membership ON true
                LEFT JOIN whiteboard.board_memberships parent_membership
                    ON parent_membership.board_id = board.parent_board_id AND parent_membership.account_id = membership.account_id
                LEFT JOIN LATERAL (
                    SELECT COALESCE(MAX(sequence) FILTER (WHERE sequence <= cutoff.sequence), 0) AS last_clear,
                        COALESCE(array_agg(sequence ORDER BY sequence), ARRAY[]::bigint[]) AS sequences
                    FROM whiteboard.board_events
                    WHERE board_id = membership.board_id AND event_type = 'BoardCleared' AND sequence <= board.last_sequence
                ) clears ON true
                LEFT JOIN LATERAL (
                    SELECT sequence, drawing FROM whiteboard.board_snapshots
                    WHERE board_id = membership.board_id AND sequence BETWEEN clears.last_clear AND cutoff.sequence
                        AND cutoff.sequence <= board.last_sequence AND drawing IS NOT NULL
                    ORDER BY sequence DESC LIMIT 1
                ) snapshot ON true
                LEFT JOIN LATERAL (
                    SELECT shape.position, NULL::bigint AS event_sequence, NULL::text AS event_type,
                        NULL::integer AS schema_version, shape.payload
                    FROM jsonb_array_elements(snapshot.drawing) WITH ORDINALITY AS shape(payload, position)
                    UNION ALL
                    SELECT NULL::bigint, stored_event.sequence, stored_event.event_type,
                        stored_event.schema_version, stored_event.payload
                    FROM whiteboard.board_events stored_event
                    WHERE stored_event.board_id = membership.board_id
                        AND stored_event.sequence > COALESCE(snapshot.sequence, clears.last_clear)
                        AND stored_event.sequence <= cutoff.sequence AND cutoff.sequence <= board.last_sequence
                ) replay ON true
                WHERE board.id = ?
                ORDER BY replay.event_sequence NULLS FIRST, replay.position
                """.formatted(BoardDirectory.NAME_SQL), rows -> {
            if (!rows.next()) {
                return Optional.empty();
            }
            String role = rows.getString("role");
            String boardName = rows.getString("board_name");
            long headSequence = rows.getLong("head_sequence");
            long displayedSequence = rows.getLong("displayed_sequence");
            if (role == null) {
                return Optional.of(new BoardRead(null, null, headSequence, displayedSequence, new BoardDrawing(), 0, List.of(), List.of(),
                        null, null));
            }

            long snapshotSequence = rows.getLong("snapshot_sequence");
            List<Long> clearSequences = List.of((Long[]) rows.getArray("clear_sequences").getArray());
            UUID parentId = rows.getObject("readable_parent_id", UUID.class);
            Long forkedAt = rows.getObject("forked_at", Long.class);
            BoardDrawing drawing = new BoardDrawing();
            List<Long> eventSequences = new ArrayList<>();
            do {
                String payload = rows.getString("payload");
                if (payload != null) {
                    Long eventSequence = rows.getObject("event_sequence", Long.class);
                    if (eventSequence == null) {
                        drawing.restore(JSON.readTree(payload));
                    } else {
                        drawing.apply(eventSequence, rows.getString("event_type"),
                                rows.getInt("schema_version"), JSON.readTree(payload));
                        eventSequences.add(eventSequence);
                    }
                }
            } while (rows.next());
            return Optional.of(new BoardRead(role, boardName, headSequence, displayedSequence,
                    drawing, snapshotSequence, eventSequences, clearSequences, parentId, forkedAt));
        }, atSequence, username, forSnapshot, boardId);
    }

    record BoardRead(String role, String name, long headSequence, long displayedSequence, BoardDrawing drawing,
            long snapshotSequence, List<Long> eventSequences, List<Long> clearSequences, UUID parentBoardId,
            Long forkedAtSequence) {

        List<String> strokePayloads() {
            return drawing.strokes().stream().map(JsonNode::toString).toList();
        }

        List<BoardDrawing.Shape> shapes() {
            return drawing.shapes();
        }
    }

    static class ShapeConflictException extends RuntimeException {
        ShapeConflictException(String message) {
            super(message);
        }
    }

    static class EventKeyConflictException extends RuntimeException {
    }
}
