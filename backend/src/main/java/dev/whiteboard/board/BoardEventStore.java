package dev.whiteboard.board;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
class BoardEventStore {

    static final int CATCH_UP_PAGE_SIZE = 100;

    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher publisher;

    BoardEventStore(JdbcTemplate jdbc, ApplicationEventPublisher publisher) {
        this.jdbc = jdbc;
        this.publisher = publisher;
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

    private OptionalLong appendEvent(UUID boardId, String username, String type, String payload, UUID requestKey) {
        if (requestKey != null) {
            // Wait for any earlier save before looking up the key or reserving a sequence.
            List<UUID> locked = jdbc.queryForList("""
                    SELECT board.id FROM whiteboard.boards board
                    JOIN whiteboard.board_memberships membership ON membership.board_id = board.id
                    WHERE board.id = ? AND membership.account_id = (SELECT id FROM whiteboard.accounts WHERE username = ?) AND membership.role = 'EDITOR'
                    FOR UPDATE OF board
                    """, UUID.class, boardId, username);
            if (locked.isEmpty()) {
                return unavailableBoard(boardId);
            }

            OptionalLong prior = findPriorEvent(boardId, username, requestKey, type, payload);
            if (prior.isPresent()) {
                return prior;
            }
        }

        // Check editor membership in the same statement that reserves the sequence.
        List<Long> sequences = jdbc.queryForList("""
                UPDATE whiteboard.boards board
                SET last_sequence = last_sequence + 1
                WHERE board.id = ? AND EXISTS (
                    SELECT 1 FROM whiteboard.board_memberships membership
                    WHERE membership.board_id = board.id
                        AND membership.account_id = (SELECT id FROM whiteboard.accounts WHERE username = ?) AND membership.role = 'EDITOR'
                )
                RETURNING last_sequence
                """, Long.class, boardId, username);

        if (sequences.isEmpty()) {
            return unavailableBoard(boardId);
        }

        long sequence = sequences.getFirst();
        jdbc.update("""
                INSERT INTO whiteboard.board_events
                    (board_id, sequence, event_type, payload, request_account_id, request_key)
                VALUES (?, ?, ?, CAST(? AS jsonb), (SELECT id FROM whiteboard.accounts WHERE username = ?), ?)
                """, boardId, sequence, type, payload, requestKey == null ? null : username, requestKey);
        publisher.publishEvent(new BoardEvent(boardId, sequence, type, payload));
        return OptionalLong.of(sequence);
    }

    private OptionalLong unavailableBoard(UUID boardId) {
        // A missing board and a denied write both return zero rows from the write guard.
        Boolean boardExists = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM whiteboard.boards WHERE id = ?)", Boolean.class, boardId);
        if (!Boolean.TRUE.equals(boardExists)) {
            throw new EmptyResultDataAccessException(1);
        }
        return OptionalLong.empty();
    }

    private OptionalLong findPriorEvent(UUID boardId, String username, UUID requestKey, String type, String payload) {
        return jdbc.query("""
                SELECT sequence, event_type = ? AND payload = CAST(? AS jsonb) AS same_event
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
        }, type, payload, boardId, username, requestKey);
    }

    Optional<Boolean> findBoardMembership(UUID boardId, String username) {
        return jdbc.queryForList("""
                SELECT EXISTS (
                    SELECT 1 FROM whiteboard.board_memberships membership
                    WHERE membership.board_id = board.id AND membership.account_id = (SELECT id FROM whiteboard.accounts WHERE username = ?)
                )
                FROM whiteboard.boards board WHERE board.id = ?
                """, Boolean.class, username, boardId).stream().findFirst();
    }

    Optional<EventPage> findEventsAfter(UUID boardId, String username, long afterSequence) {
        // The membership, head, and events all come from one PostgreSQL statement snapshot.
        return jdbc.query("""
                SELECT membership.role, board.last_sequence AS head_sequence,
                    page.sequence, page.event_type, page.payload::text AS payload
                FROM whiteboard.boards board
                LEFT JOIN whiteboard.board_memberships membership
                    ON membership.board_id = board.id AND membership.account_id = (SELECT id FROM whiteboard.accounts WHERE username = ?)
                LEFT JOIN LATERAL (
                    SELECT sequence, event_type, payload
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
            boolean member = rows.getString("role") != null;
            long head = rows.getLong("head_sequence");
            List<BoardEvent> page = new ArrayList<>();
            do {
                Long sequence = rows.getObject("sequence", Long.class);
                if (sequence != null) {
                    page.add(new BoardEvent(boardId, sequence, rows.getString("event_type"), rows.getString("payload")));
                }
            } while (rows.next());
            return Optional.of(new EventPage(member, head, List.copyOf(page)));
        }, username, afterSequence, CATCH_UP_PAGE_SIZE, boardId);
    }

    record EventPage(boolean member, long headSequence, List<BoardEvent> events) {
    }

    public Optional<BoardRead> findBoardStrokes(UUID boardId, String username, Long atSequence) {
        return jdbc.query("""
                SELECT membership.role, board.last_sequence AS head_sequence, cutoff.sequence AS displayed_sequence,
                    COALESCE(snapshot.sequence, 0) AS snapshot_sequence, clears.sequences AS clear_sequences,
                    parent_membership.board_id AS readable_parent_id,
                    CASE WHEN parent_membership.board_id IS NOT NULL THEN board.forked_at_sequence END AS forked_at,
                    replay.event_sequence, replay.payload::text AS payload
                FROM whiteboard.boards board
                CROSS JOIN LATERAL (
                    SELECT COALESCE(?, board.last_sequence) AS sequence
                ) cutoff
                LEFT JOIN whiteboard.board_memberships membership
                    ON membership.board_id = board.id AND membership.account_id = (SELECT id FROM whiteboard.accounts WHERE username = ?)
                LEFT JOIN whiteboard.board_memberships parent_membership
                    ON parent_membership.board_id = board.parent_board_id AND parent_membership.account_id = membership.account_id
                LEFT JOIN LATERAL (
                    SELECT COALESCE(MAX(sequence) FILTER (WHERE sequence <= cutoff.sequence), 0) AS last_clear,
                        COALESCE(array_agg(sequence ORDER BY sequence), ARRAY[]::bigint[]) AS sequences
                    FROM whiteboard.board_events
                    WHERE board_id = membership.board_id AND event_type = 'BoardCleared' AND sequence <= board.last_sequence
                ) clears ON true
                LEFT JOIN LATERAL (
                    SELECT sequence, strokes FROM whiteboard.board_snapshots
                    WHERE board_id = membership.board_id AND sequence BETWEEN clears.last_clear AND cutoff.sequence
                        AND cutoff.sequence <= board.last_sequence
                    ORDER BY sequence DESC LIMIT 1
                ) snapshot ON true
                LEFT JOIN LATERAL (
                    SELECT stroke.position, NULL::bigint AS event_sequence, stroke.payload
                    FROM jsonb_array_elements(snapshot.strokes) WITH ORDINALITY AS stroke(payload, position)
                    UNION ALL
                    SELECT NULL::bigint, stored_event.sequence, stored_event.payload
                    FROM whiteboard.board_events stored_event
                    WHERE stored_event.board_id = membership.board_id AND stored_event.event_type = 'StrokeAdded'
                        AND stored_event.sequence > COALESCE(snapshot.sequence, clears.last_clear)
                        AND stored_event.sequence <= cutoff.sequence AND cutoff.sequence <= board.last_sequence
                ) replay ON true
                WHERE board.id = ?
                ORDER BY replay.event_sequence NULLS FIRST, replay.position
                """, rows -> {
            if (!rows.next()) {
                return Optional.empty();
            }
            String role = rows.getString("role");
            long headSequence = rows.getLong("head_sequence");
            long displayedSequence = rows.getLong("displayed_sequence");
            if (role == null) {
                return Optional.of(new BoardRead(null, headSequence, displayedSequence, List.of(), 0, List.of(), List.of(),
                        null, null));
            }

            long snapshotSequence = rows.getLong("snapshot_sequence");
            List<Long> clearSequences = List.of((Long[]) rows.getArray("clear_sequences").getArray());
            UUID parentId = rows.getObject("readable_parent_id", UUID.class);
            Long forkedAt = rows.getObject("forked_at", Long.class);
            List<String> payloads = new ArrayList<>();
            List<Long> eventSequences = new ArrayList<>();
            do {
                // Snapshot strokes have no event sequence. An empty replay keeps only the board row.
                String payload = rows.getString("payload");
                if (payload != null) {
                    payloads.add(payload);
                    Long eventSequence = rows.getObject("event_sequence", Long.class);
                    if (eventSequence != null) {
                        eventSequences.add(eventSequence);
                    }
                }
            } while (rows.next());
            return Optional.of(new BoardRead(role, headSequence, displayedSequence,
                    payloads, snapshotSequence, eventSequences, clearSequences, parentId, forkedAt));
        }, atSequence, username, boardId);
    }

    record BoardRead(String role, long headSequence, long displayedSequence, List<String> strokePayloads,
            long snapshotSequence, List<Long> eventSequences, List<Long> clearSequences, UUID parentBoardId,
            Long forkedAtSequence) {
    }

    static class EventKeyConflictException extends RuntimeException {
    }
}
