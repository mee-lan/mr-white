package dev.whiteboard.board;

import java.util.UUID;

import dev.whiteboard.support.PostgreSqlTestConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Import(PostgreSqlTestConfiguration.class)
class BoardEventStoreTest {

    @Autowired
    private BoardEventStore events;

    @Autowired
    private JdbcTemplate jdbc;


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
