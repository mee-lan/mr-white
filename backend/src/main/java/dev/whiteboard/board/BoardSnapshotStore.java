package dev.whiteboard.board;

import java.util.UUID;

import dev.whiteboard.operations.OperationalMetrics;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
class BoardSnapshotStore {

    private final JdbcTemplate jdbc;
    private final BoardEventStore events;
    private final JsonMapper json;
    private final OperationalMetrics metrics;

    BoardSnapshotStore(JdbcTemplate jdbc, BoardEventStore events, JsonMapper json, OperationalMetrics metrics) {
        this.metrics = metrics;
        this.jdbc = jdbc;
        this.events = events;
        this.json = json;
    }

    void generate(UUID boardId, long cutoff, long interval) {
        long started = System.nanoTime();
        boolean success = false;
        try {
            generateSnapshot(boardId, cutoff, interval);
            success = true;
        } finally {
            metrics.finished(OperationalMetrics.Operation.SNAPSHOT, started, success);
        }
    }

    private void generateSnapshot(UUID boardId, long cutoff, long interval) {
        if (interval <= 0) {
            throw new IllegalArgumentException("Snapshot interval must be positive");
        }
        if (cutoff <= 0 || cutoff % interval != 0) {
            throw new IllegalArgumentException("Snapshot cutoff must be a positive interval boundary");
        }

        // An accepted cutoff is an immutable prefix, even if new writes commit before the insert.
        var board = events.readForSnapshot(boardId, cutoff).filter(read -> cutoff <= read.headSequence())
                .orElseThrow(() -> new IllegalArgumentException("Board is unknown or snapshot cutoff exceeds the committed head"));
        jdbc.update("""
                INSERT INTO whiteboard.board_snapshots (board_id, sequence, strokes, drawing)
                VALUES (?, ?, CAST(? AS jsonb), CAST(? AS jsonb))
                ON CONFLICT (board_id, sequence) DO UPDATE SET drawing = EXCLUDED.drawing, strokes = EXCLUDED.strokes
                    WHERE board_snapshots.drawing IS NULL
                """, boardId, cutoff, json.writeValueAsString(board.drawing().strokes()), json.writeValueAsString(board.shapes()));
    }
}
