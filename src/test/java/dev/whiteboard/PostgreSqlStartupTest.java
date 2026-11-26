package dev.whiteboard;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgreSqlStartupTest.Containers.class)
class PostgreSqlStartupTest {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void startsAndAppliesV1ToFreshPostgreSql() {
        assertThat(port).as("the embedded web server's port").isPositive();
        assertThat(jdbc.queryForObject(
                "SELECT to_regnamespace('whiteboard') IS NOT NULL", Boolean.class))
                .as("V1 created the whiteboard schema").isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT success FROM public.flyway_schema_history WHERE version = '1'", Boolean.class))
                .as("Flyway recorded a successful V1").isTrue();
    }

    @Test
    void createsBoardCountersAndScopesEventSequencesToEachBoard() {
        UUID firstBoard = UUID.randomUUID();
        UUID secondBoard = UUID.randomUUID();
        String createBoard = "INSERT INTO whiteboard.boards (id) VALUES (?) RETURNING last_sequence";
        String insertEvent = """
                INSERT INTO whiteboard.board_events (board_id, sequence, event_type, payload)
                VALUES (?, 1, 'StrokeAdded', '{}'::jsonb)
                """;

        assertThat(jdbc.queryForObject(createBoard, Long.class, firstBoard)).isZero();
        assertThat(jdbc.queryForObject(createBoard, Long.class, secondBoard)).isZero();

        assertThat(jdbc.update(insertEvent, firstBoard)).isEqualTo(1);
        assertThat(jdbc.update(insertEvent, secondBoard)).isEqualTo(1);
        assertThatThrownBy(() -> jdbc.update(insertEvent, firstBoard)).isInstanceOf(DuplicateKeyException.class);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Containers {

        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return new PostgreSQLContainer("postgres:17");
        }
    }
}
