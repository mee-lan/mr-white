package dev.whiteboard;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import static org.assertj.core.api.Assertions.assertThat;

// Keep the web startup check runnable without Docker.
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration")
class WhiteboardApplicationTest {

    @LocalServerPort
    private int port;

    @Test
    void startsAnEmbeddedWebServer() {
        assertThat(port).isPositive();
    }
}
