package dev.whiteboard.board;

import java.time.Duration;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import dev.whiteboard.support.PostgreSqlTestConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Import(PostgreSqlTestConfiguration.class)
class BoardEventStoreTest {

    @Autowired
    private BoardEventStore events;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @Test
    void allocatesConsecutiveSequencesWhileAnotherEditorWaitsForTheBoardLock() throws Exception {
        UUID boardId = UUID.randomUUID();
        jdbc.update("INSERT INTO whiteboard.boards (id) VALUES (?)", boardId);
        jdbc.update("""
                INSERT INTO whiteboard.board_memberships (board_id, username, role)
                VALUES (?, 'maya', 'EDITOR'), (?, 'lee', 'EDITOR')
                """, boardId, boardId);
        String blueStroke = """
                {"points": [{"x": 10, "y": 10}, {"x": 10, "y": 30}, {"x": 40, "y": 30}],
                 "color": "#0000ff", "width": 4}
                """;
        String redStroke = """
                {"points": [{"x": 1, "y": 2}, {"x": 3, "y": 4}], "color": "#ff0000", "width": 2}
                """;
        TransactionTemplate transaction = new TransactionTemplate(transactions);
        CompletableFuture<Integer> leePid = new CompletableFuture<>();

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<OptionalLong> leeSave = transaction.execute(mayaTransaction -> {
                int mayaPid = databasePid();
                assertThat(events.appendStroke(boardId, "maya", blueStroke)).hasValue(1L);

                Future<OptionalLong> pending = executor.submit(() -> transaction.execute(leeTransaction -> {
                    jdbc.execute("SET LOCAL lock_timeout = '15s'");
                    leePid.complete(databasePid());
                    return events.appendStroke(boardId, "lee", redStroke);
                }));

                // Poll on Maya's connection while her transaction still holds the board lock.
                await("Lee is blocked by Maya in PostgreSQL").pollInSameThread().atMost(Duration.ofSeconds(8))
                        .until(() -> {
                            Integer pid = leePid.getNow(null);
                            return pid != null && Boolean.TRUE.equals(jdbc.queryForObject(
                                    "SELECT ? = ANY(pg_blocking_pids(?))", Boolean.class, mayaPid, pid));
                        });
                return pending;
            });

            assertThat(leeSave.get(5, TimeUnit.SECONDS)).hasValue(2L);
        }

        assertThat(jdbc.query("""
                SELECT sequence, payload ->> 'color' AS color
                FROM whiteboard.board_events WHERE board_id = ? ORDER BY sequence
                """, (row, index) -> Map.entry(row.getLong("sequence"), row.getString("color")), boardId))
                .containsExactly(Map.entry(1L, "#0000ff"), Map.entry(2L, "#ff0000"));
        assertThat(jdbc.queryForObject("SELECT last_sequence FROM whiteboard.boards WHERE id = ?",
                Long.class, boardId)).isEqualTo(2L);
    }

    private int databasePid() {
        return jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
    }

    @Test
    void reusesTheSequenceAfterAnAppendRollsBack() {
        UUID boardId = UUID.randomUUID();
        jdbc.update("INSERT INTO whiteboard.boards (id) VALUES (?)", boardId);
        jdbc.update("INSERT INTO whiteboard.board_memberships (board_id, username, role) VALUES (?, 'maya', 'EDITOR')",
                boardId);

        // Malformed JSON makes the insert fail after the counter update.
        assertThatThrownBy(() -> events.appendStroke(boardId, "maya", "{"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM whiteboard.board_events WHERE board_id = ?", Long.class, boardId))
                .as("events after the rejected append").isZero();


        // The rolled-back sequence is available to the next valid save.
        String stroke = """
                {"points": [{"x": 10, "y": 10}, {"x": 10, "y": 30}, {"x": 40, "y": 30}],
                 "color": "#0000ff", "width": 4}
                """;
        assertThat(events.appendStroke(boardId, "maya", stroke))
                .as("sequence after the rejected append").hasValue(1L);
        assertThat(jdbc.queryForObject("""
                SELECT payload = CAST(? AS jsonb)
                FROM whiteboard.board_events
                WHERE board_id = ? AND sequence = 1 AND event_type = 'StrokeAdded'
                """, Boolean.class, stroke, boardId)).as("the saved stroke payload").isTrue();
    }

    @Test
    void leavesTheCounterUntouchedWhenTheCallerIsAViewer() {
        UUID boardId = UUID.randomUUID();
        jdbc.update("INSERT INTO whiteboard.boards (id) VALUES (?)", boardId);
        jdbc.update("INSERT INTO whiteboard.board_memberships (board_id, username, role) VALUES (?, 'lee', 'VIEWER')",
                boardId);

        assertThat(events.appendStroke(boardId, "lee", "{}")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT last_sequence FROM whiteboard.boards WHERE id = ?",
                Long.class, boardId)).isZero();
    }
}
