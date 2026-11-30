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
        if (requestKey != null) {
            // Wait for any earlier save before looking up the key or reserving a sequence.
            List<UUID> locked = jdbc.queryForList("""
                    SELECT board.id FROM whiteboard.boards board
                    JOIN whiteboard.board_memberships membership ON membership.board_id = board.id
                    WHERE board.id = ? AND membership.username = ? AND membership.role = 'EDITOR'
                    FOR UPDATE OF board
                    """, UUID.class, boardId, username);
            if (locked.isEmpty()) {
                return unavailableBoard(boardId);
            }

            OptionalLong prior = findPriorStroke(boardId, username, requestKey, payload);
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
                        AND membership.username = ? AND membership.role = 'EDITOR'
                )
                RETURNING last_sequence
                """, Long.class, boardId, username);

        if (sequences.isEmpty()) {
            return unavailableBoard(boardId);
        }

        long sequence = sequences.getFirst();
        jdbc.update("""
                INSERT INTO whiteboard.board_events
                    (board_id, sequence, event_type, payload, request_username, request_key)
                VALUES (?, ?, 'StrokeAdded', CAST(? AS jsonb), ?, ?)
                """, boardId, sequence, payload, requestKey == null ? null : username, requestKey);
        publisher.publishEvent(new StrokeAdded(boardId, sequence, payload));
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

    private OptionalLong findPriorStroke(UUID boardId, String username, UUID requestKey, String payload) {
        return jdbc.query("""
                SELECT sequence, payload = CAST(? AS jsonb) AS same_stroke
                FROM whiteboard.board_events
                WHERE board_id = ? AND request_username = ? AND request_key = ?
                """, rows -> {
            if (!rows.next()) {
                return OptionalLong.empty();
            }
            if (!rows.getBoolean("same_stroke")) {
                throw new StrokeKeyConflictException();
            }
            return OptionalLong.of(rows.getLong("sequence"));
        }, payload, boardId, username, requestKey);
    }

    Optional<Boolean> findBoardMembership(UUID boardId, String username) {
        return jdbc.queryForList("""
                SELECT EXISTS (
                    SELECT 1 FROM whiteboard.board_memberships membership
                    WHERE membership.board_id = board.id AND membership.username = ?
                )
                FROM whiteboard.boards board WHERE board.id = ?
                """, Boolean.class, username, boardId).stream().findFirst();
    }

    public Optional<BoardRead> findBoardStrokes(UUID boardId, String username, Long atSequence) {
        // Keep the cutoff in the join so version zero still returns the board row.
        return jdbc.query("""
                SELECT board.last_sequence, membership.username IS NOT NULL AS is_member,
                    stored_event.payload::text AS payload
                FROM whiteboard.boards board
                LEFT JOIN whiteboard.board_memberships membership
                    ON membership.board_id = board.id AND membership.username = ?
                LEFT JOIN whiteboard.board_events stored_event
                    ON stored_event.board_id = membership.board_id AND stored_event.event_type = 'StrokeAdded'
                    AND COALESCE(?, board.last_sequence) BETWEEN stored_event.sequence AND board.last_sequence
                WHERE board.id = ?
                ORDER BY stored_event.sequence
                """, rows -> {
            if (!rows.next()) {
                return Optional.empty();
            }
            long lastSequence = rows.getLong("last_sequence");
            if (!rows.getBoolean("is_member")) {
                return Optional.of(new BoardRead(false, lastSequence, List.of()));
            }

            List<String> payloads = new ArrayList<>();
            do {
                // A version with no matching strokes has a null payload from the left join.
                String payload = rows.getString("payload");
                if (payload != null) {
                    payloads.add(payload);
                }
            } while (rows.next());
            return Optional.of(new BoardRead(true, lastSequence, payloads));
        }, username, atSequence, boardId);
    }

    record BoardRead(boolean member, long lastSequence, List<String> strokePayloads) {
    }

    static class StrokeKeyConflictException extends RuntimeException {
    }
}
