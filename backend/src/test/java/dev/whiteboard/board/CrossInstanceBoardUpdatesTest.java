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
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import dev.whiteboard.WhiteboardApplication;
import dev.whiteboard.support.AccountTestClient;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.extension.ExtendWith;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.filter.OncePerRequestFilter;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static dev.whiteboard.support.AccountTestClient.cookie;

@Timeout(120)
class CrossInstanceBoardUpdatesTest {

    private final AccountTestClient accounts = new AccountTestClient();

    private static final String STROKE = """
            {"points":[{"x":10,"y":20},{"x":30,"y":40}],"color":"#123456","width":4}
            """;
    private static final String SECOND_STROKE = """
            {"points":[{"x":50,"y":60},{"x":70,"y":80}],"color":"#cc2222","width":3}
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

    @Test
    void logoutOnARevokesRefreshOnBWhileTheCopiedJwtAndStreamLastUntilExpiry() throws Exception {
        withCluster(10, cluster -> {
            UUID board = createBoard(cluster.a().getBean(JdbcTemplate.class));
            URI boardA = boardUri(cluster.a(), board);
            URI boardB = boardUri(cluster.b(), board);
            var login = accounts.login(boardA, "lee", StrokeSaveReloadTest.LEE_PASSWORD);
            String access = cookie(login, "WB_ACCESS");
            String refresh = cookie(login, "WB_REFRESH");
            try (HttpClient client = HttpClient.newHttpClient(); HttpClient editor = editor()) {
                var readOnB = HttpRequest.newBuilder(boardB).header("Cookie", access).GET().build();
                assertThat(client.send(readOnB, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(200);
                var response = client.send(HttpRequest.newBuilder(boardB.resolve(boardB.getPath() + "/events"))
                        .header("Cookie", access).GET().build(), HttpResponse.BodyHandlers.ofInputStream());
                assertThat(response.statusCode()).isEqualTo(200);
                try (EventStream stream = new EventStream(response.body())) {
                    stream.expectReady("B");
                    var csrf = client.send(HttpRequest.newBuilder(boardA.resolve("/auth/csrf")).GET().build(),
                            HttpResponse.BodyHandlers.discarding());
                    var logout = client.send(HttpRequest.newBuilder(boardA.resolve("/auth/logout"))
                            .header("Cookie", access + "; " + cookie(csrf, "WB_CSRF"))
                            .header("X-CSRF-TOKEN", csrf.headers().firstValue("X-CSRF-TOKEN").orElseThrow())
                            .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.discarding());
                    assertThat(logout.statusCode()).isEqualTo(204);
                    var renewal = client.send(HttpRequest.newBuilder(boardB.resolve("/auth/refresh"))
                            .header("Cookie", refresh + "; " + cookie(csrf, "WB_CSRF"))
                            .header("X-CSRF-TOKEN", csrf.headers().firstValue("X-CSRF-TOKEN").orElseThrow())
                            .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.discarding());
                    assertThat(renewal.statusCode()).isEqualTo(401);
                    assertThat(client.send(readOnB, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(200);
                    assertSaveReceipt(saveStroke(editor, boardA, UUID.randomUUID()));
                    assertStrokeNotice(stream.next("copied JWT may still receive notices before expiry"));

                    await().atMost(Duration.ofSeconds(12)).until(
                            () -> client.send(readOnB, HttpResponse.BodyHandlers.discarding()).statusCode() == 401);
                    assertSaveReceipt(saveStroke(editor, boardB, UUID.randomUUID()), 2);
                    assertThat(stream.next("B closes the expired stream without sending the next stroke"))
                            .containsExactly("SSE stream ended");
                }
            }
        });
    }

    @Test
    void watcherRetainsItsCursorAfterInstanceLossAndRetryKeepsTheOriginalSequence() throws Exception {
        verifyFailoverAndRetry(false);
    }

    @Test
    @EnabledIfSystemProperty(named = "whiteboard.measureRecovery", matches = "true")
    void measuresInstanceFailoverRecovery() throws Exception {
        for (int run = 0; run < 5; run++) {
            verifyFailoverAndRetry(true);
        }
    }

    private void verifyFailoverAndRetry(boolean reportTiming) throws Exception {
        withCluster(cluster -> {
            JdbcTemplate jdbc = cluster.b().getBean(JdbcTemplate.class);
            UUID board = createBoard(jdbc);
            URI boardA = boardUri(cluster.a(), board);
            URI boardB = boardUri(cluster.b(), board);
            UUID originalKey = UUID.randomUUID();
            long stoppedAt;

            try (HttpClient editorA = editor(); HttpClient editorB = editor(); HttpClient viewer = HttpClient.newHttpClient();
                    BoardWatcher watcher = new BoardWatcher(viewer, boardA,
                            accounts.accessCookie(boardA, "lee", StrokeSaveReloadTest.LEE_PASSWORD), false)) {
                try (BoardWatcher.Subscription onA = watcher.connect()) {
                    onA.ready().get(5, TimeUnit.SECONDS);
                    assertSaveReceipt(saveStroke(editorA, boardA, originalKey));
                    await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertDrawing(watcher, 1, STROKE));

                    stoppedAt = System.nanoTime();
                    cluster.a().close();
                    onA.ended().handle((unused, failure) -> null).get(5, TimeUnit.SECONDS);
                    assertThat(cluster.a().isActive()).isFalse();
                }

                assertSaveReceipt(saveStroke(editorB, boardB, UUID.randomUUID(), SECOND_STROKE), 2);
                assertDrawing(watcher, 1, STROKE);

                CatchUpRequests requestsOnB = cluster.b().getBean(CatchUpRequests.class);
                assertThatThrownBy(() -> watcher.reconnectTo(boardUri(cluster.b(), UUID.randomUUID())))
                        .isInstanceOf(IllegalArgumentException.class);
                long reconnectAt = System.nanoTime();
                try (BoardWatcher.Subscription onB = watcher.reconnectTo(boardB).get(5, TimeUnit.SECONDS)) {
                    onB.ready().get(5, TimeUnit.SECONDS);
                    long recoveredAt = System.nanoTime();
                    assertThat(requestsOnB.cursors).as("first catch-up on B").startsWith("1");
                    assertDrawing(watcher, 2, STROKE, SECOND_STROKE);
                    assertCommittedCount(jdbc, board, 2L);

                    HttpResponse<String> fresh = viewer.send(
                            request(boardB, "lee", StrokeSaveReloadTest.LEE_PASSWORD).GET().build(),
                            HttpResponse.BodyHandlers.ofString());
                    assertThat(fresh.statusCode()).isEqualTo(200);
                    var freshBoard = cluster.b().getBean(JsonMapper.class).readTree(fresh.body());
                    BoardWatcher.State recovered = watcher.state().get(5, TimeUnit.SECONDS);
                    assertThat(freshBoard.path("headSequence").asLong()).isEqualTo(recovered.cursor());
                    JSONAssert.assertEquals(freshBoard.path("strokes").toString(), recovered.strokes().toString(),
                            JSONCompareMode.STRICT);

                    assertSaveReceipt(saveStroke(editorB, boardB, originalKey));
                    assertCommittedCount(jdbc, board, 2L);
                    watcher.periodicCheck().get(5, TimeUnit.SECONDS);
                    assertThat(requestsOnB.cursors).as("catch-up after retry").endsWith("2");
                    assertThat(watcher.state().get(5, TimeUnit.SECONDS)).isEqualTo(recovered);
                    if (reportTiming) {
                        System.out.printf(Locale.ROOT, "P5-D4 failover recovery_ms=%.3f reconnect_ms=%.3f%n",
                                (recoveredAt - stoppedAt) / 1_000_000.0, (recoveredAt - reconnectAt) / 1_000_000.0);
                    }
                }
            }
        });
    }

    private void assertDrawing(BoardWatcher watcher, long cursor, String... strokes) throws Exception {
        BoardWatcher.State state = watcher.state().get(5, TimeUnit.SECONDS);
        assertThat(state.cursor()).isEqualTo(cursor);
        JSONAssert.assertEquals("[" + String.join(",", strokes) + "]", state.strokes().toString(),
                JSONCompareMode.STRICT);
    }

    private void withCluster(ClusterScenario scenario) throws Exception {
        withCluster(600, scenario);
    }

    private void withCluster(int accessSeconds, ClusterScenario scenario) throws Exception {
        String channel = "whiteboard:test:" + UUID.randomUUID();
        String jwtKey = Base64.getEncoder().encodeToString(new SecureRandom().generateSeed(32));
        try (PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");
                GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
                        .withExposedPorts(6379)) {
            postgres.start();
            redis.start();
            try (ConfigurableApplicationContext a = startInstance(postgres, redis, channel, jwtKey, accessSeconds);
                    ConfigurableApplicationContext b = startInstance(postgres, redis, channel, jwtKey, accessSeconds)) {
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
            String channel, String jwtKey, int accessSeconds) {
        return new SpringApplicationBuilder(WhiteboardApplication.class, CatchUpTestConfiguration.class).run(
                "--whiteboard.auth.jwt-key=" + jwtKey,
                "--whiteboard.auth.access-seconds=" + accessSeconds,
                "--whiteboard.auth.secure-cookies=false", "--whiteboard.auth.provision-demo=true",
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
                INSERT INTO whiteboard.board_memberships (board_id, account_id, role)
                SELECT ?, id, CASE username WHEN 'maya' THEN 'EDITOR' ELSE 'VIEWER' END
                FROM whiteboard.accounts WHERE username IN ('maya', 'lee')
                """, boardId);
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
        return saveStroke(editor, board, key, STROKE);
    }

    private HttpResponse<String> saveStroke(HttpClient editor, URI board, UUID key, String stroke)
            throws IOException, InterruptedException {
        HttpResponse<Void> read = editor.send(request(board, "maya", StrokeSaveReloadTest.MAYA_PASSWORD).GET().build(),
                HttpResponse.BodyHandlers.discarding());
        assertThat(read.statusCode()).as("load board for CSRF token").isEqualTo(200);
        HttpRequest save = request(URI.create(board + "/strokes"), "maya", StrokeSaveReloadTest.MAYA_PASSWORD)
                .header("Content-Type", "application/json").header("Idempotency-Key", key.toString())
                .header("X-CSRF-TOKEN", read.headers().firstValue("X-CSRF-TOKEN").orElseThrow())
                .POST(HttpRequest.BodyPublishers.ofString(stroke)).build();
        return editor.send(save, HttpResponse.BodyHandlers.ofString());
    }

    private void assertSaveReceipt(HttpResponse<String> saved) throws Exception {
        assertSaveReceipt(saved, 1);
    }

    private void assertSaveReceipt(HttpResponse<String> saved, long sequence) throws Exception {
        assertThat(saved.statusCode()).isEqualTo(201);
        JSONAssert.assertEquals("{\"sequence\":%d}".formatted(sequence), saved.body(), JSONCompareMode.STRICT);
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
        return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5))
                .header("Cookie", accounts.accessCookie(uri, username, password));
    }

    private void assertStrokeNotice(List<String> frame) throws Exception {
        assertThat(frame).hasSize(3).startsWith("id:1", "event:StrokeAdded");
        assertThat(frame.getLast()).startsWith("data:");
        JSONAssert.assertEquals(STROKE, frame.getLast().substring("data:".length()), JSONCompareMode.STRICT);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class CatchUpTestConfiguration {

        @Bean
        CatchUpRequests catchUpRequests() {
            return new CatchUpRequests();
        }
    }

    private static final class CatchUpRequests extends OncePerRequestFilter {
        private final List<String> cursors = new CopyOnWriteArrayList<>();

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            if (request.getRequestURI().endsWith("/catch-up")) {
                cursors.add(request.getParameter("afterSequence"));
            }
            chain.doFilter(request, response);
        }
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
