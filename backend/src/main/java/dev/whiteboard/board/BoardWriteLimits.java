package dev.whiteboard.board;

import java.time.OffsetDateTime;
import java.util.UUID;

import dev.whiteboard.operations.OperationalMetrics;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
final class BoardWriteLimits {

    private final JdbcTemplate jdbc;
    private final OperationalMetrics metrics;
    private final boolean enabled;
    private final double userRate;
    private final int userBurst;
    private final double boardRate;
    private final int boardBurst;

    BoardWriteLimits(JdbcTemplate jdbc, OperationalMetrics metrics,
            @Value("${whiteboard.limits.enabled:false}") boolean enabled,
            @Value("${whiteboard.limits.user-per-second:20}") double userRate,
            @Value("${whiteboard.limits.user-burst:40}") int userBurst,
            @Value("${whiteboard.limits.board-per-second:100}") double boardRate,
            @Value("${whiteboard.limits.board-burst:200}") int boardBurst) {
        if (!Double.isFinite(userRate) || userRate <= 0 || userBurst < 1
                || !Double.isFinite(boardRate) || boardRate <= 0 || boardBurst < 1) {
            throw new IllegalArgumentException("Write rates and bursts must be positive and finite");
        }
        this.jdbc = jdbc;
        this.metrics = metrics;
        this.enabled = enabled;
        this.userRate = userRate;
        this.userBurst = userBurst;
        this.boardRate = boardRate;
        this.boardBurst = boardBurst;
    }

    // Called inside the event transaction, after authorization and existing-key lookup.
    void admit(UUID board, String username) {
        if (!enabled) {
            return;
        }
        UUID account = jdbc.queryForObject("SELECT id FROM whiteboard.accounts WHERE username = ?", UUID.class, username);
        // Every caller acquires user then board budgets. Rejection rolls both changes back.
        spend("user", account, userRate, userBurst);
        spend("board", board, boardRate, boardBurst);
    }

    private void spend(String scope, UUID subject, double rate, int burst) {
        jdbc.update("""
                INSERT INTO whiteboard.write_budgets (scope, subject_id, tokens, updated_at)
                VALUES (?, ?, ?, clock_timestamp()) ON CONFLICT DO NOTHING
                """, scope, subject, burst);
        var bucket = jdbc.queryForObject("""
                SELECT tokens, updated_at FROM whiteboard.write_budgets
                WHERE scope = ? AND subject_id = ? FOR UPDATE
                """, (row, index) -> new Bucket(row.getDouble("tokens"), row.getObject("updated_at", OffsetDateTime.class)),
                scope, subject);
        // Read database time after waiting for the row lock, not at transaction start.
        OffsetDateTime now = jdbc.queryForObject("SELECT clock_timestamp()", OffsetDateTime.class);
        double elapsed = Math.max(0, java.time.Duration.between(bucket.updatedAt(), now).toNanos() / 1_000_000_000.0);
        double available = Math.min(burst, bucket.tokens() + elapsed * rate);
        if (available < 1) {
            metrics.rejected("user".equals(scope));
            throw new Exceeded(scope, Math.max(1, (long) Math.ceil((1 - available) / rate)));
        }
        jdbc.update("""
                UPDATE whiteboard.write_budgets SET tokens = ?, updated_at = GREATEST(updated_at, ?)
                WHERE scope = ? AND subject_id = ?
                """, available - 1, now, scope, subject);
    }

    private record Bucket(double tokens, OffsetDateTime updatedAt) { }

    static final class Exceeded extends RuntimeException {
        private final long retryAfter;

        Exceeded(String scope, long retryAfter) {
            super("The " + scope + " write budget is exhausted");
            this.retryAfter = retryAfter;
        }

        long retryAfter() {
            return retryAfter;
        }
    }
}
