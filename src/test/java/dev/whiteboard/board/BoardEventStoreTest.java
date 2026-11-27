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

        //First test rejected event returns sequence number 0
        assertThatThrownBy(() -> events.appendStroke(boardId, "{"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM whiteboard.board_events WHERE board_id = ?", Long.class, boardId))
                .as("events after the rejected append").isZero();


        //Accepted event must increment the sequence number
        String stroke = """
                {"points": [{"x": 10, "y": 10}, {"x": 10, "y": 30}, {"x": 40, "y": 30}],
                 "color": "#0000ff", "width": 4}
                """;
        assertThat(events.appendStroke(boardId, stroke))
                .as("sequence after the rejected append").isEqualTo(1L);
        assertThat(jdbc.queryForObject("""
                SELECT payload = CAST(? AS jsonb)
                FROM whiteboard.board_events
                WHERE board_id = ? AND sequence = 1 AND event_type = 'StrokeAdded'
                """, Boolean.class, stroke, boardId)).as("the saved stroke payload").isTrue();
    }
}
