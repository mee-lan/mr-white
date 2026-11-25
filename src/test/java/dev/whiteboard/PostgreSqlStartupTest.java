package dev.whiteboard;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;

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

    @TestConfiguration(proxyBeanMethods = false)
    static class Containers {

        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return new PostgreSQLContainer("postgres:17");
        }
    }
}
