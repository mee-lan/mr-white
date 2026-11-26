package dev.whiteboard;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
class BoardEventStore {

    private final JdbcTemplate jdbc;

    BoardEventStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public long appendStroke(UUID boardId, String payload) {
        long sequence = jdbc.queryForObject("""
                UPDATE whiteboard.boards
                SET last_sequence = last_sequence + 1
                WHERE id = ?
                RETURNING last_sequence
                """, Long.class, boardId);

        jdbc.update("""
                INSERT INTO whiteboard.board_events (board_id, sequence, event_type, payload)
                VALUES (?, ?, 'StrokeAdded', CAST(? AS jsonb))
                """, boardId, sequence, payload);
        return sequence;
    }

    public Optional<List<String>> findStrokePayloads(UUID boardId) {
        List<String> payloads = jdbc.queryForList("""
                SELECT stored_event.payload::text
                FROM whiteboard.boards board
                LEFT JOIN whiteboard.board_events stored_event
                    ON stored_event.board_id = board.id AND stored_event.event_type = 'StrokeAdded'
                WHERE board.id = ?
                ORDER BY stored_event.sequence
                """, String.class, boardId);

        if (payloads.isEmpty()) {
            return Optional.empty();
        }

        // An existing board with no strokes has one null payload from the left join.
        return Optional.of(payloads.stream().filter(Objects::nonNull).toList());
    }
}
