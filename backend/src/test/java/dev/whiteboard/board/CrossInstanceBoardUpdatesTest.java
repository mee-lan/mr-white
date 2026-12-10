package dev.whiteboard.board;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import dev.whiteboard.WhiteboardApplication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;

class CrossInstanceBoardUpdatesTest {

    private static final String STROKE = """
            {"points":[{"x":10,"y":20},{"x":30,"y":40}],"color":"#123456","width":4}
            """;

    @Test
    @Timeout(120)
    void aSaveThroughAReachesBothInstancesOnceAndStaysOnItsBoard() throws Exception {
        String channel = "whiteboard:test:" + UUID.randomUUID();
        try (PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");
                GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
                        .withExposedPorts(6379)) {
            postgres.start();
            redis.start();
            try (ConfigurableApplicationContext a = startInstance(postgres, redis, channel);
                    ConfigurableApplicationContext b = startInstance(postgres, redis, channel);
                    HttpClient editor = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
                    HttpClient viewer = HttpClient.newHttpClient()) {
                JdbcTemplate jdbc = a.getBean(JdbcTemplate.class);
                UUID board = createBoard(jdbc);
                UUID otherBoard = createBoard(jdbc);
                URI boardA = boardUri(a, board);
                URI boardB = boardUri(b, board);
                assertThat(boardA.getPort()).isNotEqualTo(boardB.getPort());

                try (EventStream onA = subscribe(viewer, boardA);
                        EventStream onB = subscribe(viewer, boardB);
                        EventStream other = subscribe(viewer, boardUri(b, otherBoard))) {
                    onA.expectReady("A");
                    onB.expectReady("B");
                    other.expectReady("other board");
                    var subscriptions = redis.execInContainer("redis-cli", "--raw", "PUBSUB", "NUMSUB", channel);
                    assertThat(subscriptions.getExitCode()).isZero();
                    assertThat(subscriptions.getStdout().lines().toList())
                            .as("one Redis subscription per instance").containsExactly(channel, "2");

                    HttpResponse<String> saved = saveStroke(editor, boardA);
                    assertThat(saved.statusCode()).isEqualTo(201);
                    JSONAssert.assertEquals("{\"sequence\":1}", saved.body(), JSONCompareMode.STRICT);
                    assertThat(jdbc.queryForObject("""
                            SELECT sequence FROM whiteboard.board_events WHERE board_id = ?
                            """, Long.class, board)).isEqualTo(1L);

                    assertStrokeNotice(onA.next("notice on A"));
                    assertStrokeNotice(onB.next("notice on B"));
                    assertThat(onA.poll(500)).as("duplicate on A after both deliveries").isNull();
                    assertThat(onB.poll(500)).as("duplicate on B after both deliveries").isNull();
                    assertThat(other.poll(500)).as("notice for the other board").isNull();
                }
            }
        }
    }

    private ConfigurableApplicationContext startInstance(PostgreSQLContainer postgres, GenericContainer<?> redis,
            String channel) {
        return new SpringApplicationBuilder(WhiteboardApplication.class).run(
                "--server.port=0", "--server.shutdown=immediate", "--spring.profiles.active=redis",
                "--spring.datasource.url=" + postgres.getJdbcUrl(),
                "--spring.datasource.username=" + postgres.getUsername(),
                "--spring.datasource.password=" + postgres.getPassword(),
                "--spring.data.redis.host=" + redis.getHost(),
                "--spring.data.redis.port=" + redis.getMappedPort(6379),
                "--whiteboard.notices.redis-channel=" + channel,
                "--WHITEBOARD_MAYA_PASSWORD=" + StrokeSaveReloadTest.MAYA_PASSWORD,
                "--WHITEBOARD_LEE_PASSWORD=" + StrokeSaveReloadTest.LEE_PASSWORD);
    }

    private UUID createBoard(JdbcTemplate jdbc) {
        UUID boardId = UUID.randomUUID();
        jdbc.update("INSERT INTO whiteboard.boards (id) VALUES (?)", boardId);
        jdbc.update("""
                INSERT INTO whiteboard.board_memberships (board_id, username, role)
                VALUES (?, 'maya', 'EDITOR'), (?, 'lee', 'VIEWER')
                """, boardId, boardId);
        return boardId;
    }

    private URI boardUri(ConfigurableApplicationContext app, UUID board) {
        return URI.create("http://localhost:" + app.getEnvironment().getRequiredProperty("local.server.port")
                + "/boards/" + board);
    }

    private EventStream subscribe(HttpClient viewer, URI board) throws IOException, InterruptedException {
        HttpResponse<InputStream> response = viewer.send(
                request(URI.create(board + "/events"), "lee", StrokeSaveReloadTest.LEE_PASSWORD)
                        .header("Accept", "text/event-stream").GET().build(),
                HttpResponse.BodyHandlers.ofInputStream());
        InputStream body = response.body();
        if (response.statusCode() != 200) {
            body.close();
            throw new AssertionError("SSE subscribe returned HTTP " + response.statusCode());
        }
        return new EventStream(body);
    }

    private HttpResponse<String> saveStroke(HttpClient editor, URI board) throws IOException, InterruptedException {
        HttpResponse<Void> read = editor.send(request(board, "maya", StrokeSaveReloadTest.MAYA_PASSWORD).GET().build(),
                HttpResponse.BodyHandlers.discarding());
        assertThat(read.statusCode()).as("load board for CSRF token").isEqualTo(200);
        HttpRequest save = request(URI.create(board + "/strokes"), "maya", StrokeSaveReloadTest.MAYA_PASSWORD)
                .header("Content-Type", "application/json").header("Idempotency-Key", UUID.randomUUID().toString())
                .header("X-CSRF-TOKEN", read.headers().firstValue("X-CSRF-TOKEN").orElseThrow())
                .POST(HttpRequest.BodyPublishers.ofString(STROKE)).build();
        return editor.send(save, HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(URI uri, String username, String password) {
        String credentials = Base64.getEncoder()
                .encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));
        return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5))
                .header("Authorization", "Basic " + credentials);
    }

    private void assertStrokeNotice(List<String> frame) throws Exception {
        assertThat(frame).hasSize(3).startsWith("id:1", "event:StrokeAdded");
        assertThat(frame.getLast()).startsWith("data:");
        JSONAssert.assertEquals(STROKE, frame.getLast().substring("data:".length()), JSONCompareMode.STRICT);
    }

    private static final class EventStream implements AutoCloseable {

        private final InputStream body;
        private final BlockingQueue<List<String>> frames = new LinkedBlockingQueue<>();

        private EventStream(InputStream body) {
            this.body = body;
            Thread.startVirtualThread(this::readFrames);
        }

        private void readFrames() {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8))) {
                List<String> frame = new ArrayList<>();
                for (String line; (line = reader.readLine()) != null;) {
                    if (line.isEmpty()) {
                        frames.add(List.copyOf(frame));
                        frame.clear();
                    } else {
                        frame.add(line);
                    }
                }
                frames.add(List.of("SSE stream ended"));
            } catch (IOException exception) {
                frames.add(List.of("SSE read failed: " + exception.getMessage()));
            }
        }

        private List<String> poll(long milliseconds) throws InterruptedException {
            return frames.poll(milliseconds, TimeUnit.MILLISECONDS);
        }

        private List<String> next(String description) throws InterruptedException {
            List<String> frame = poll(5000);
            assertThat(frame).as(description).isNotNull();
            return frame;
        }

        private void expectReady(String subscriber) throws InterruptedException {
            assertThat(next("ready on " + subscriber)).containsExactly("event:ready", "data:connected");
        }

        @Override
        public void close() throws IOException {
            body.close();
        }
    }
}
