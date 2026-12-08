package dev.whiteboard.board;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class BoardSnapshotStore {

    private final JdbcTemplate jdbc;

    BoardSnapshotStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void generate(UUID boardId, long cutoff, long interval) {
        if (interval <= 0) {
            throw new IllegalArgumentException("Snapshot interval must be positive");
        }
        if (cutoff <= 0 || cutoff % interval != 0) {
            throw new IllegalArgumentException("Snapshot cutoff must be a positive interval boundary");
        }

        // Check the head and read the ordered strokes from the same committed database view.
        Boolean eligible = jdbc.queryForObject("""
                WITH target AS (
                    SELECT id, CAST(? AS bigint) AS cutoff
                    FROM whiteboard.boards WHERE id = ?
                ), eligible AS (
                    SELECT target.id, target.cutoff
                    FROM target JOIN whiteboard.boards board ON board.id = target.id
                    WHERE target.cutoff <= board.last_sequence
                ), created AS (
                    INSERT INTO whiteboard.board_snapshots (board_id, sequence, strokes)
                    SELECT eligible.id, eligible.cutoff,
                        COALESCE(jsonb_agg(event.payload ORDER BY event.sequence)
                            FILTER (WHERE event.sequence IS NOT NULL), '[]'::jsonb)
                    FROM eligible
                    CROSS JOIN LATERAL (
                        SELECT COALESCE(MAX(sequence), 0) AS sequence FROM whiteboard.board_events
                        WHERE board_id = eligible.id AND event_type = 'BoardCleared' AND sequence <= eligible.cutoff
                    ) last_clear
                    LEFT JOIN whiteboard.board_events event
                        ON event.board_id = eligible.id AND event.sequence <= eligible.cutoff
                        AND event.sequence > last_clear.sequence AND event.event_type = 'StrokeAdded'
                    GROUP BY eligible.id, eligible.cutoff
                    ON CONFLICT (board_id, sequence) DO NOTHING
                )
                SELECT EXISTS (SELECT 1 FROM eligible)
                """, Boolean.class, cutoff, boardId);
        if (!Boolean.TRUE.equals(eligible)) {
            throw new IllegalArgumentException("Board is unknown or snapshot cutoff exceeds the committed head");
        }
    }
}
