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
import org.junit.jupiter.api.extension.ExtendWith;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;

@Timeout(120)
class CrossInstanceBoardUpdatesTest {

    private static final String STROKE = """
            {"points":[{"x":10,"y":20},{"x":30,"y":40}],"color":"#123456","width":4}
            """;

    @Test
    void aSaveThroughAReachesBothInstancesOnceAndStaysOnItsBoard() throws Exception {
        withCluster(cluster -> {
            try (HttpClient editor = editor(); HttpClient viewer = HttpClient.newHttpClient()) {
                JdbcTemplate jdbc = cluster.a().getBean(JdbcTemplate.class);
                UUID board = createBoard(jdbc);
                UUID otherBoard = createBoard(jdbc);
                URI boardA = boardUri(cluster.a(), board);
                URI boardB = boardUri(cluster.b(), board);
                assertThat(boardA.getPort()).isNotEqualTo(boardB.getPort());

                try (EventStream onA = subscribe(viewer, boardA);
                        EventStream onB = subscribe(viewer, boardB);
                        EventStream other = subscribe(viewer, boardUri(cluster.b(), otherBoard))) {
                    onA.expectReady("A");
                    onB.expectReady("B");
                    other.expectReady("other board");

                    assertSaveReceipt(saveStroke(editor, boardA, UUID.randomUUID()));
                    assertCommittedCount(jdbc, board, 1L);

                    assertStrokeNotice(onA.next("notice on A"));
                    assertStrokeNotice(onB.next("notice on B"));
                    assertThat(onA.poll(500)).as("duplicate on A after both deliveries").isNull();
                    assertThat(onB.poll(500)).as("duplicate on B after both deliveries").isNull();
                    assertThat(other.poll(500)).as("notice for the other board").isNull();
                }
            }
        });
    }

    @Test
    void rollbackAndSameKeyRetrySendNoAdditionalNotices() throws Exception {
        withCluster(cluster -> {
            JdbcTemplate jdbc = cluster.a().getBean(JdbcTemplate.class);
            UUID board = createBoard(jdbc);
            URI boardA = boardUri(cluster.a(), board);
            URI boardB = boardUri(cluster.b(), board);
            UUID key = UUID.randomUUID();

            try (HttpClient editorA = editor(); HttpClient editorB = editor(); HttpClient viewer = HttpClient.newHttpClient();
                    EventStream onA = subscribe(viewer, boardA); EventStream onB = subscribe(viewer, boardB)) {
                onA.expectReady("A");
                onB.expectReady("B");
                BoardEventStore store = cluster.a().getBean(BoardEventStore.class);
                new TransactionTemplate(cluster.a().getBean(PlatformTransactionManager.class))
                        .executeWithoutResult(transaction -> {
                            assertThat(store.appendStroke(board, "maya", STROKE, key)).hasValue(1L);
                            transaction.setRollbackOnly();
                        });
                assertCommittedCount(jdbc, board, 0L);
                assertThat(onA.poll(500)).as("notice on A after rollback").isNull();
                assertThat(onB.poll(500)).as("notice on B after rollback").isNull();

                assertSaveReceipt(saveStroke(editorA, boardA, key));
                assertStrokeNotice(onA.next("committed notice on A"));
                assertStrokeNotice(onB.next("committed notice on B"));
                assertSaveReceipt(saveStroke(editorB, boardB, key));
                assertCommittedCount(jdbc, board, 1L);
                assertThat(onA.poll(500)).as("additional notice on A after retry").isNull();
                assertThat(onB.poll(500)).as("additional notice on B after retry").isNull();
            }
        });
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void aRedisPublishRejectionLeavesTheSaveAvailableThroughCatchUp(CapturedOutput output) throws Exception {
        withCluster(cluster -> {
            JdbcTemplate jdbc = cluster.a().getBean(JdbcTemplate.class);
            UUID board = createBoard(jdbc);
            URI boardA = boardUri(cluster.a(), board);
            URI boardB = boardUri(cluster.b(), board);

            try (HttpClient editor = editor(); HttpClient viewer = HttpClient.newHttpClient();
                    EventStream onA = subscribe(viewer, boardA); EventStream onB = subscribe(viewer, boardB)) {
                onA.expectReady("A");
                onB.expectReady("B");

                // Redis remains available to subscribers but refuses the real PUBLISH command.
                var acl = cluster.redis().execInContainer("redis-cli", "--raw", "ACL", "SETUSER", "default", "-publish");
                assertThat(acl.getExitCode()).isZero();
                assertThat(acl.getStdout().strip()).isEqualTo("OK");
                assertSaveReceipt(saveStroke(editor, boardA, UUID.randomUUID()));
                assertCommittedCount(jdbc, board, 1L);
                assertThat(output.getAll()).contains("Could not publish committed board notice for board "
                        + board + " at sequence 1", "NOPERM");

                HttpResponse<String> page = catchUp(viewer, boardB, 0);
                assertThat(page.statusCode()).isEqualTo(200);
                JSONAssert.assertEquals("""
                        {"headSequence":1,"events":[{"sequence":1,"type":"StrokeAdded","payload":%s}]}
                        """.formatted(STROKE), page.body(), JSONCompareMode.STRICT);
                HttpResponse<String> atHead = catchUp(viewer, boardB, 1);
                assertThat(atHead.statusCode()).isEqualTo(200);
                JSONAssert.assertEquals("{\"headSequence\":1,\"events\":[]}", atHead.body(), JSONCompareMode.STRICT);
                assertThat(onA.poll(500)).as("notice on A after Redis rejected the publish").isNull();
                assertThat(onB.poll(500)).as("notice on B after Redis rejected the publish").isNull();
            }
        });
    }

    private void withCluster(ClusterScenario scenario) throws Exception {
        String channel = "whiteboard:test:" + UUID.randomUUID();
        try (PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");
                GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
                        .withExposedPorts(6379)) {
            postgres.start();
            redis.start();
            try (ConfigurableApplicationContext a = startInstance(postgres, redis, channel);
                    ConfigurableApplicationContext b = startInstance(postgres, redis, channel)) {
                var subscriptions = redis.execInContainer("redis-cli", "--raw", "PUBSUB", "NUMSUB", channel);
                assertThat(subscriptions.getExitCode()).isZero();
                assertThat(subscriptions.getStdout().lines().toList())
                        .as("one Redis subscription per instance").containsExactly(channel, "2");
                scenario.run(new Cluster(a, b, redis));
            }
        }
    }

    private record Cluster(ConfigurableApplicationContext a, ConfigurableApplicationContext b, GenericContainer<?> redis) {
    }

    @FunctionalInterface
    private interface ClusterScenario {
        void run(Cluster cluster) throws Exception;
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

    private HttpClient editor() {
        return HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    }

    private HttpResponse<String> saveStroke(HttpClient editor, URI board, UUID key) throws IOException, InterruptedException {
        HttpResponse<Void> read = editor.send(request(board, "maya", StrokeSaveReloadTest.MAYA_PASSWORD).GET().build(),
                HttpResponse.BodyHandlers.discarding());
        assertThat(read.statusCode()).as("load board for CSRF token").isEqualTo(200);
        HttpRequest save = request(URI.create(board + "/strokes"), "maya", StrokeSaveReloadTest.MAYA_PASSWORD)
                .header("Content-Type", "application/json").header("Idempotency-Key", key.toString())
                .header("X-CSRF-TOKEN", read.headers().firstValue("X-CSRF-TOKEN").orElseThrow())
                .POST(HttpRequest.BodyPublishers.ofString(STROKE)).build();
        return editor.send(save, HttpResponse.BodyHandlers.ofString());
    }

    private void assertSaveReceipt(HttpResponse<String> saved) throws Exception {
        assertThat(saved.statusCode()).isEqualTo(201);
        JSONAssert.assertEquals("{\"sequence\":1}", saved.body(), JSONCompareMode.STRICT);
    }

    private void assertCommittedCount(JdbcTemplate jdbc, UUID board, long expected) {
        assertThat(jdbc.queryForObject("SELECT last_sequence FROM whiteboard.boards WHERE id = ?", Long.class, board))
                .as("committed board head").isEqualTo(expected);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM whiteboard.board_events WHERE board_id = ?", Long.class, board))
                .as("committed event count").isEqualTo(expected);
    }

    private HttpResponse<String> catchUp(HttpClient viewer, URI board, long cursor) throws IOException, InterruptedException {
        return viewer.send(request(URI.create(board + "/catch-up?afterSequence=" + cursor),
                "lee", StrokeSaveReloadTest.LEE_PASSWORD).GET().build(), HttpResponse.BodyHandlers.ofString());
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
