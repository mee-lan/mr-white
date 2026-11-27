package dev.whiteboard.board;

import java.util.ArrayList;
import java.util.List;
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

    public Optional<BoardRead> findBoardStrokes(UUID boardId, String username) {
        return jdbc.query("""
                SELECT membership.username IS NOT NULL AS is_member, stored_event.payload::text AS payload
                FROM whiteboard.boards board
                LEFT JOIN whiteboard.board_memberships membership
                    ON membership.board_id = board.id AND membership.username = ?
                LEFT JOIN whiteboard.board_events stored_event
                    ON stored_event.board_id = membership.board_id AND stored_event.event_type = 'StrokeAdded'
                WHERE board.id = ?
                ORDER BY stored_event.sequence
                """, rows -> {
            if (!rows.next()) {
                return Optional.empty();
            }
            if (!rows.getBoolean("is_member")) {
                return Optional.of(new BoardRead(false, List.of()));
            }

            List<String> payloads = new ArrayList<>();
            do {
                // An existing empty board has a null payload from the left join.
                String payload = rows.getString("payload");
                if (payload != null) {
                    payloads.add(payload);
                }
            } while (rows.next());
            return Optional.of(new BoardRead(true, payloads));
        }, username, boardId);
    }

    record BoardRead(boolean member, List<String> strokePayloads) {
    }
}
