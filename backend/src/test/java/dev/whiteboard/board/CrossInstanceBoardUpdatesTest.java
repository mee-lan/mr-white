package dev.whiteboard.board;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.CookieManager;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import dev.whiteboard.WhiteboardApplication;
import io.micrometer.core.instrument.MeterRegistry;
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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.filter.OncePerRequestFilter;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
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
    void sharesWriteBudgetsAcrossInstancesWithoutChargingRetriesOrConsumingSequences() throws Exception {
        withCluster(600, cluster -> {
            JdbcTemplate jdbc = cluster.a().getBean(JdbcTemplate.class);
            UUID board = createBoard(jdbc);
            URI boardA = boardUri(cluster.a(), board);
            URI boardB = boardUri(cluster.b(), board);
            UUID key = UUID.randomUUID();
            try (HttpClient a = editor(); HttpClient b = editor()) {
                assertSaveReceipt(saveStroke(a, boardA, key), 1);
                HttpResponse<String> rejected = saveStroke(b, boardB, UUID.randomUUID());
                assertThat(rejected.statusCode()).isEqualTo(429);
                assertThat(Long.parseLong(rejected.headers().firstValue("Retry-After").orElseThrow())).isPositive();
                UUID otherBoard = createBoard(jdbc);
                assertThat(saveStroke(b, boardUri(cluster.b(), otherBoard), UUID.randomUUID()).statusCode()).isEqualTo(429);
                assertCommittedCount(jdbc, otherBoard, 0);

                assertSaveReceipt(saveStroke(b, boardB, key), 1);
                assertThat(saveStroke(b, boardB, key, SECOND_STROKE).statusCode()).isEqualTo(409);
                assertCommittedCount(jdbc, board, 1);
            }
        }, "--whiteboard.limits.enabled=true", "--whiteboard.limits.user-burst=1",
                "--whiteboard.limits.user-per-second=0.001");
    }

    @Test
    void boardBudgetRollsBackRefillsAndSerializesCompetingInstances() throws Exception {
        withCluster(600, cluster -> {
            JdbcTemplate jdbc = cluster.a().getBean(JdbcTemplate.class);
            BoardEventStore a = cluster.a().getBean(BoardEventStore.class);
            BoardEventStore b = cluster.b().getBean(BoardEventStore.class);
            UUID board = createBoard(jdbc);
            jdbc.update("UPDATE whiteboard.board_memberships SET role = 'EDITOR' WHERE board_id = ?", board);
            UUID key = UUID.randomUUID();
            new TransactionTemplate(cluster.a().getBean(PlatformTransactionManager.class))
                    .executeWithoutResult(transaction -> {
                        assertThat(a.appendStroke(board, "maya", STROKE, key)).hasValue(1);
                        transaction.setRollbackOnly();
                    });
            assertCommittedCount(jdbc, board, 0);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM whiteboard.write_budgets", Long.class)).isZero();
            assertThat(a.appendStroke(board, "maya", STROKE, key)).hasValue(1);
            assertThatThrownBy(() -> b.appendStroke(board, "lee", STROKE, UUID.randomUUID()))
                    .isInstanceOf(BoardWriteLimits.Exceeded.class).hasMessageContaining("board");
            assertThat(jdbc.queryForObject("""
                    SELECT count(*) FROM whiteboard.write_budgets WHERE scope = 'user'
                        AND subject_id = (SELECT id FROM whiteboard.accounts WHERE username = 'lee')
                    """, Long.class)).isZero();
            assertThat(b.appendStroke(board, "maya", STROKE, key)).hasValue(1);
            assertCommittedCount(jdbc, board, 1);

            // Advance stored refill origins, avoiding a slow wall-clock wait in the boundary check.
            jdbc.update("UPDATE whiteboard.write_budgets SET updated_at = clock_timestamp() - interval '2000 seconds'");
            var deniedPublish = cluster.redis().execInContainer("redis-cli", "ACL", "SETUSER", "default", "-publish");
            assertThat(deniedPublish.getStdout().strip()).isEqualTo("OK");
            assertThat(b.appendStroke(board, "lee", STROKE, UUID.randomUUID())).hasValue(2);
            assertCommittedCount(jdbc, board, 2);

            UUID contested = createBoard(jdbc);
            jdbc.update("UPDATE whiteboard.board_memberships SET role = 'EDITOR' WHERE board_id = ?", contested);
            try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
                var first = workers.submit(() -> attemptLimitedSave(a, contested, "maya"));
                var second = workers.submit(() -> attemptLimitedSave(b, contested, "lee"));
                assertThat(List.of(first.get(5, TimeUnit.SECONDS), second.get(5, TimeUnit.SECONDS)))
                        .containsExactlyInAnyOrder(true, false);
            }
            assertCommittedCount(jdbc, contested, 1);
        }, "--whiteboard.limits.enabled=true", "--whiteboard.limits.user-burst=2",
                "--whiteboard.limits.user-per-second=0.001", "--whiteboard.limits.board-burst=1",
                "--whiteboard.limits.board-per-second=0.001");
    }

    private boolean attemptLimitedSave(BoardEventStore store, UUID board, String username) {
        try {
            return store.appendStroke(board, username, STROKE, UUID.randomUUID()).isPresent();
        } catch (BoardWriteLimits.Exceeded exception) {
            return false;
        }
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    @Timeout(300)
    void exportsBoundedOperationalSignalsOnTheManagementPort(CapturedOutput output) throws Exception {
        withCluster(600, cluster -> {
            JdbcTemplate jdbc = cluster.a().getBean(JdbcTemplate.class);
            UUID board = createBoard(jdbc);
            BoardEventStore store = cluster.a().getBean(BoardEventStore.class);
            UUID key = UUID.randomUUID();
            store.appendStroke(board, "maya", STROKE, key);
            store.appendStroke(board, "maya", STROKE, key);
            store.findBoardStrokes(board, "maya", null);
            cluster.a().getBean(BoardSnapshotStore.class).generate(board, 1, 1);
            assertThatThrownBy(() -> store.appendStroke(board, "maya", STROKE, UUID.randomUUID()))
                    .isInstanceOf(BoardWriteLimits.Exceeded.class);
            try (HttpClient client = HttpClient.newHttpClient()) {
                URI base = boardUri(cluster.a(), board).resolve("/");
                assertThat(client.send(HttpRequest.newBuilder(base.resolve("actuator/prometheus")).GET().build(),
                        HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(404);
                URI management = URI.create("http://127.0.0.1:" + cluster.a().getEnvironment()
                        .getRequiredProperty("local.management.port") + "/actuator/prometheus");
                var scrape = client.send(HttpRequest.newBuilder(management).GET().build(), HttpResponse.BodyHandlers.ofString());
                assertThat(scrape.statusCode()).isEqualTo(200);
                assertThat(scrape.body()).contains("whiteboard_events_committed_total 1.0", "whiteboard_writes_retried_total 1.0",
                        "whiteboard_writes_rejected_total{scope=\"user\"} 1.0", "whiteboard_operation_seconds_bucket",
                        "whiteboard_replay_rows_sum", "hikaricp_connections_active", "jvm_memory_used_bytes");
                assertThat(scrape.body()).doesNotContain(board.toString(), "maya", "#123456", "WB_ACCESS", "points");
                if (Boolean.getBoolean("whiteboard.verifyDashboard")) {
                    verifyDashboard(management);
                }
            }
            var denied = cluster.redis().execInContainer("redis-cli", "ACL", "SETUSER", "default", "-publish");
            assertThat(denied.getStdout().strip()).isEqualTo("OK");
            // Another board is allowed after advancing the user bucket's refill origin.
            jdbc.update("UPDATE whiteboard.write_budgets SET updated_at = clock_timestamp() - interval '2000 seconds'");
            store.appendStroke(board, "maya", STROKE, UUID.randomUUID());
            assertThat(output.getAll()).contains("\"event\":\"operational_failure\"", "\"operation\":\"durable_notice\"");
            assertThat(output.getAll()).doesNotContain("#123456", "\"points\"");
        }, "--management.server.port=0", "--management.server.address=127.0.0.1",
                "--management.endpoints.web.exposure.include=health,prometheus", "--logging.structured.format.console=logstash",
                "--whiteboard.limits.enabled=true", "--whiteboard.limits.user-burst=1", "--whiteboard.limits.user-per-second=0.001");
    }

    private void verifyDashboard(URI management) throws Exception {
        org.testcontainers.Testcontainers.exposeHostPorts(management.getPort());
        java.nio.file.Path root = java.nio.file.Path.of("../ops/observability").toAbsolutePath().normalize();
        String config = "global:\n  scrape_interval: 1s\nscrape_configs:\n  - job_name: whiteboard\n"
                + "    metrics_path: /actuator/prometheus\n    static_configs:\n      - targets: ['host.testcontainers.internal:"
                + management.getPort() + "']\n";
        try (var network = org.testcontainers.containers.Network.newNetwork();
                GenericContainer<?> prometheus = new GenericContainer<>(DockerImageName.parse("prom/prometheus:v3.8.0"))
                        .withNetwork(network).withNetworkAliases("prometheus").withExposedPorts(9090)
                        .withCopyToContainer(org.testcontainers.images.builder.Transferable.of(config), "/etc/prometheus/prometheus.yml");
                GenericContainer<?> grafana = new GenericContainer<>(DockerImageName.parse("grafana/grafana:12.3.0"))
                        .withNetwork(network).withExposedPorts(3000)
                        .withEnv("GF_AUTH_ANONYMOUS_ENABLED", "true").withEnv("GF_AUTH_ANONYMOUS_ORG_ROLE", "Viewer")
                        .withCopyFileToContainer(org.testcontainers.utility.MountableFile.forHostPath(root.resolve("grafana/dashboards")),
                                "/var/lib/grafana/dashboards")
                        .withCopyFileToContainer(org.testcontainers.utility.MountableFile.forHostPath(root.resolve("grafana/provisioning/dashboards")),
                                "/etc/grafana/provisioning/dashboards")
                        .withCopyToContainer(org.testcontainers.images.builder.Transferable.of("apiVersion: 1\ndatasources:\n"
                                + "  - name: Prometheus\n    uid: whiteboard-prometheus\n    type: prometheus\n    access: proxy\n"
                                + "    url: http://prometheus:9090\n    isDefault: true\n"),
                                "/etc/grafana/provisioning/datasources/prometheus.yaml")) {
            prometheus.start();
            grafana.start();
            String base = "http://" + grafana.getHost() + ":" + grafana.getMappedPort(3000);
            try (HttpClient client = HttpClient.newHttpClient()) {
                await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
                    var dashboard = client.send(HttpRequest.newBuilder(URI.create(base + "/api/dashboards/uid/whiteboard-operations"))
                            .GET().build(), HttpResponse.BodyHandlers.ofString());
                    assertThat(dashboard.statusCode()).isEqualTo(200);
                    assertThat(JsonMapper.builder().build().readTree(dashboard.body()).at("/dashboard/panels").size()).isEqualTo(13);
                    String query = java.net.URLEncoder.encode("whiteboard_events_committed_total", StandardCharsets.UTF_8);
                    var data = client.send(HttpRequest.newBuilder(URI.create(base
                            + "/api/datasources/proxy/uid/whiteboard-prometheus/api/v1/query?query=" + query))
                            .GET().build(), HttpResponse.BodyHandlers.ofString());
                    assertThat(data.statusCode()).isEqualTo(200);
                    assertThat(JsonMapper.builder().build().readTree(data.body()).at("/data/result/0/value/1").asText()).isEqualTo("1");
                });
                for (String signal : List.of("whiteboard_writes_rejected_total{scope=\"user\"}",
                        "whiteboard_operation_seconds_count{operation=\"replay\",outcome=\"success\"}")) {
                    var data = client.send(HttpRequest.newBuilder(URI.create(base
                            + "/api/datasources/proxy/uid/whiteboard-prometheus/api/v1/query?query="
                            + java.net.URLEncoder.encode(signal, StandardCharsets.UTF_8))).GET().build(),
                            HttpResponse.BodyHandlers.ofString());
                    assertThat(Double.parseDouble(JsonMapper.builder().build().readTree(data.body())
                            .at("/data/result/0/value/1").asText())).as(signal).isPositive();
                }
                JsonNode dashboard = JsonMapper.builder().build().readTree(java.nio.file.Files.readString(root.resolve("grafana/dashboards/whiteboard.json")));
                for (JsonNode panel : dashboard.path("panels")) {
                    String expression = panel.at("/targets/0/expr").asText().replace("$__rate_interval", "1m");
                    var data = client.send(HttpRequest.newBuilder(URI.create(base
                            + "/api/datasources/proxy/uid/whiteboard-prometheus/api/v1/query?query="
                            + java.net.URLEncoder.encode(expression, StandardCharsets.UTF_8))).GET().build(),
                            HttpResponse.BodyHandlers.ofString());
                    assertThat(JsonMapper.builder().build().readTree(data.body()).path("status").asText()).as(panel.path("title").asText()).isEqualTo("success");
                }
            }
        }
    }

    @Test
    void authorizesAPresenceWebSocketBeforeUpgrading() throws Exception {
        withCluster(cluster -> {
            JdbcTemplate jdbc = cluster.a().getBean(JdbcTemplate.class);
            URI allowed = boardUri(cluster.a(), createBoard(jdbc));
            UUID otherBoard = createBoard(jdbc);
            jdbc.update("""
                    DELETE FROM whiteboard.board_memberships
                    WHERE board_id = ? AND account_id = (SELECT id FROM whiteboard.accounts WHERE username = 'lee')
                    """, otherBoard);
            URI forbidden = boardUri(cluster.a(), otherBoard);
            String access = accounts.accessCookie(allowed, "lee", StrokeSaveReloadTest.LEE_PASSWORD);
            String origin = "http://" + allowed.getRawAuthority();
            try (HttpClient browser = HttpClient.newHttpClient()) {
                assertPresenceRejected(browser, forbidden, access, origin, 403);
                assertPresenceRejected(browser, allowed, null, origin, 401);
                assertPresenceRejected(browser, allowed, access, "https://other.example", 403);
                assertPresenceRejected(browser, allowed, access, null, 403);
                assertPresenceRejected(browser, allowed.resolve("/boards/not-a-uuid"), access, origin, 400);
                assertPresenceRejected(browser, boardUri(cluster.a(), UUID.randomUUID()), access, origin, 404);
                WebSocket viewer = presenceSocket(browser, access, origin)
                        .buildAsync(presenceUri(allowed), new WebSocket.Listener() { }).get(5, TimeUnit.SECONDS);
                viewer.abort();
            }
        });
    }

    @Test
    void resumesThePresenceLeaseAcrossInstancesAndOnlyTheCurrentConnectionCanEndIt() throws Exception {
        withCluster(cluster -> {
            UUID boardId = createBoard(cluster.a().getBean(JdbcTemplate.class));
            URI boardA = boardUri(cluster.a(), boardId);
            URI boardB = boardUri(cluster.b(), boardId);
            String login = accounts.accessCookie(boardA, "lee", StrokeSaveReloadTest.LEE_PASSWORD);
            String otherLogin = cookie(accounts.login(boardB, "lee", StrokeSaveReloadTest.LEE_PASSWORD), "WB_ACCESS");
            try (HttpClient browser = HttpClient.newHttpClient();
                    PresenceClient original = openPresence(browser, boardA, login);
                    PresenceClient other = openPresence(browser, boardB, otherLogin)) {
                original.send("{\"type\":\"join\"}");
                String lease = original.next("joined").path("leaseId").asText();
                UUID.fromString(lease);
                String resume = "{\"type\":\"join\",\"leaseId\":\"%s\"}".formatted(lease);
                other.send(resume);
                assertThat(other.next("error").path("code").asText()).isEqualTo("lease-unavailable");
                assertThat(other.closed()).isEqualTo(1008);

                try (PresenceClient resumed = openPresence(browser, boardB, login)) {
                    resumed.send(resume);
                    assertThat(resumed.next("joined").path("leaseId").asText()).isEqualTo(lease);

                    assertThat(original.closed()).isEqualTo(1008);
                    resumed.send("{\"type\":\"heartbeat\"}");
                    resumed.next("heartbeat");
                }

                try (PresenceClient reconnected = openPresence(browser, boardA, login)) {
                    reconnected.send(resume);
                    assertThat(reconnected.next("joined").path("leaseId").asText()).isEqualTo(lease);
                    reconnected.send("{\"type\":\"leave\"}");
                    assertThat(reconnected.closed()).isEqualTo(WebSocket.NORMAL_CLOSURE);
                }

                try (PresenceClient afterLeave = openPresence(browser, boardB, login)) {
                    afterLeave.send(resume);
                    assertThat(afterLeave.next("error").path("code").asText()).isEqualTo("lease-unavailable");
                }
            }
        });
    }

    @Test
    void closesAnIdlePresenceSocketAndDeniesHeartbeatAfterMembershipRemoval() throws Exception {
        withCluster(cluster -> {
            JdbcTemplate jdbc = cluster.a().getBean(JdbcTemplate.class);
            UUID boardId = createBoard(jdbc);
            URI boardA = boardUri(cluster.a(), boardId);
            URI boardB = boardUri(cluster.b(), boardId);
            String login = accounts.accessCookie(boardA, "lee", StrokeSaveReloadTest.LEE_PASSWORD);
            try (HttpClient browser = HttpClient.newHttpClient();
                    PresenceClient active = openPresence(browser, boardA, login);
                    PresenceClient idle = openPresence(browser, boardB, login)) {
                active.send("{\"type\":\"join\"}");
                active.next("joined");
                idle.send("{\"type\":\"join\"}");
                idle.next("joined");

                jdbc.update("""
                        DELETE FROM whiteboard.board_memberships
                        WHERE board_id = ? AND account_id = (SELECT id FROM whiteboard.accounts WHERE username = 'lee')
                        """, boardId);
                active.send("{\"type\":\"heartbeat\"}");
                assertThat(active.closed()).isEqualTo(1008);
                assertThat(idle.closed()).isEqualTo(1008);
                var remaining = cluster.redis().execInContainer("redis-cli", "EXISTS",
                        "whiteboard:local:presence:{" + boardId + "}:leases");
                assertThat(remaining.getExitCode()).isZero();
                assertThat(remaining.getStdout().strip()).isEqualTo("0");
            }
        });
    }

    @Test
    void reconcilesTheLatestCursorAcrossInstancesEvenWhenRedisCannotPublish() throws Exception {
        withCluster(cluster -> {
            JdbcTemplate jdbc = cluster.a().getBean(JdbcTemplate.class);
            UUID boardId = createBoard(jdbc);
            URI boardA = boardUri(cluster.a(), boardId);
            URI boardB = boardUri(cluster.b(), boardId);
            URI otherBoard = boardUri(cluster.b(), createBoard(jdbc));
            String mayaLogin = accounts.accessCookie(boardA, "maya", StrokeSaveReloadTest.MAYA_PASSWORD);
            String leeLogin = accounts.accessCookie(boardB, "lee", StrokeSaveReloadTest.LEE_PASSWORD);
            try (HttpClient browser = HttpClient.newHttpClient();
                    PresenceClient maya = openPresence(browser, boardA, mayaLogin);
                    PresenceClient lee = openPresence(browser, boardB, leeLogin);
                    PresenceClient foreign = openPresence(browser, otherBoard, leeLogin)) {
                maya.send("{\"type\":\"join\"}");
                JsonNode joined = maya.next("joined");
                String mayaCursor = joined.path("cursorId").asText();
                String mayaLease = joined.path("leaseId").asText();
                lee.send("{\"type\":\"join\"}");
                lee.next("joined");
                foreign.send("{\"type\":\"join\"}");
                foreign.next("joined");
                JsonNode initial = lee.awaitSnapshot(s -> s.path("members").size() == 2, Duration.ofSeconds(3));
                assertThat(initial.path("cursorHz").asInt()).isEqualTo(20);
                assertThat(mayaCursor).isNotEmpty().isNotEqualTo(mayaLease);
                assertThat(initial.toString()).doesNotContain(mayaLease);
                assertThat(cursorX(initial, mayaCursor)).isEqualTo(-1);
                assertThat(foreign.awaitSnapshot(s -> true, Duration.ofSeconds(2)).path("members").size()).isEqualTo(1);

                maya.send("{\"type\":\"cursor\",\"counter\":1,\"position\":{\"x\":40,\"y\":60}}");
                lee.awaitSnapshot(s -> cursorX(s, mayaCursor) == 40, Duration.ofSeconds(2));
                maya.send("{\"type\":\"cursor\",\"counter\":2,\"position\":null}");
                lee.awaitSnapshot(s -> cursorX(s, mayaCursor) == -1, Duration.ofSeconds(2));
                maya.send("{\"type\":\"cursor\",\"counter\":3,\"position\":{\"x\":55,\"y\":60}}");
                lee.awaitSnapshot(s -> cursorX(s, mayaCursor) == 55, Duration.ofSeconds(2));

                // The Redis datastore remains readable and writable, but no client can publish.
                var acl = cluster.redis().execInContainer("redis-cli", "--raw", "ACL", "SETUSER", "default", "-publish");
                assertThat(acl.getStdout().strip()).isEqualTo("OK");
                var rejected = cluster.redis().execInContainer("redis-cli", "--raw", "PUBLISH", "probe", "notice");
                assertThat(rejected.getStdout()).contains("NOPERM");
                // Wait out the old cursor deadline, then anchor to the next periodic reconciliation.
                // Leave margin so the next cursor is still within its independent five-second lifetime.
                lee.awaitSnapshot(s -> cursorX(s, mayaCursor) == -1, Duration.ofSeconds(7));
                lee.awaitSnapshot(s -> true, Duration.ofSeconds(6));
                assertThat(lee.messages.poll(300, TimeUnit.MILLISECONDS)).isNull();
                maya.send("{\"type\":\"cursor\",\"counter\":4,\"position\":{\"x\":90,\"y\":60}}");
                lee.awaitSnapshot(s -> cursorX(s, mayaCursor) == 90, Duration.ofSeconds(6));
                assertThat(foreign.awaitSnapshot(s -> true, Duration.ofSeconds(6)).path("members").size()).isEqualTo(1);

                // Closing the transport leaves the lease in Redis. The roster must still filter a revoked member.
                maya.disconnect();
                jdbc.update("""
                        DELETE FROM whiteboard.board_memberships
                        WHERE board_id = ? AND account_id = (SELECT id FROM whiteboard.accounts WHERE username = 'maya')
                        """, boardId);
                lee.awaitSnapshot(s -> s.path("members").size() == 1, Duration.ofSeconds(6));
                var lingering = cluster.redis().execInContainer("redis-cli", "HEXISTS",
                        "whiteboard:local:presence:{" + boardId + "}:leases", mayaLease);
                assertThat(lingering.getStdout().strip()).isEqualTo("1");
                assertCommittedCount(jdbc, boardId, 0);
            }
        });
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void aStalledPresenceReaderTimesOutWhileAnotherPeerAndDurableSseKeepUp(CapturedOutput output) throws Exception {
        withCluster(600, cluster -> {
            JdbcTemplate jdbc = cluster.a().getBean(JdbcTemplate.class);
            UUID boardId = createBoard(jdbc);
            URI boardA = boardUri(cluster.a(), boardId);
            URI boardB = boardUri(cluster.b(), boardId);
            String mayaLogin = accounts.accessCookie(boardA, "maya", StrokeSaveReloadTest.MAYA_PASSWORD);
            String leeLogin = accounts.accessCookie(boardB, "lee", StrokeSaveReloadTest.LEE_PASSWORD);
            try (HttpClient browser = HttpClient.newHttpClient();
                    HttpClient editor = editor();
                    EventStream durable = subscribe(browser, boardB);
                    PresenceClient maya = openPresence(browser, boardA, mayaLogin);
                    PresenceClient lee = openPresence(browser, boardB, leeLogin);
                    StalledPresenceReader stalled = new StalledPresenceReader(boardB, leeLogin);
                    var workers = Executors.newVirtualThreadPerTaskExecutor()) {
                durable.expectReady("durable subscriber");
                maya.send("{\"type\":\"join\"}");
                String cursorId = maya.next("joined").path("cursorId").asText();
                lee.send("{\"type\":\"join\"}");
                lee.next("joined");
                lee.awaitSnapshot(snapshot -> snapshot.path("members").size() == 2
                        && snapshot.path("members").valueStream().anyMatch(member -> member.path("tabs").size() == 2),
                        Duration.ofSeconds(5));

                var flood = workers.submit(() -> {
                    for (int position = 1; position <= 420; position++) {
                        maya.send("""
                                {"type":"cursor","counter":%d,"position":{"x":%d,"y":300}}
                                """.formatted(position, position));
                        Thread.sleep(20);
                    }
                    return null;
                });
                lee.awaitSnapshot(snapshot -> cursorX(snapshot, cursorId) > 0, Duration.ofSeconds(5));
                assertSaveReceipt(saveStroke(editor, boardA, UUID.randomUUID()));
                assertStrokeNotice(durable.next("durable event during cursor load"));
                assertThat(catchUp(browser, boardB, 0).body()).contains("\"headSequence\":1");
                flood.get(20, TimeUnit.SECONDS);
                lee.awaitSnapshot(snapshot -> cursorX(snapshot, cursorId) == 420, Duration.ofSeconds(5));
                await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                        assertThat(output.getAll()).contains("Presence snapshot send timed out"));
                assertCommittedCount(jdbc, boardId, 1);
            }
        }, "--whiteboard.test.socket-send-buffer=1024",
                "--logging.level.dev.whiteboard.presence.PresenceFanout=DEBUG");
    }

    private static int cursorX(JsonNode snapshot, String id) {
        for (JsonNode member : snapshot.path("members")) {
            for (JsonNode tab : member.path("tabs")) {
                if (id.equals(tab.path("cursorId").asText())) {
                    return tab.path("cursor").path("x").asInt(-1);
                }
            }
        }
        return -1;
    }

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
                assertThat(cluster.a().getBean(MeterRegistry.class).get("whiteboard.events.committed").counter().count()).isEqualTo(1);
                assertThat(cluster.b().getBean(MeterRegistry.class).get("whiteboard.events.committed").counter().count()).isZero();
                assertThat(cluster.a().getBean(MeterRegistry.class).get("whiteboard.connections").tag("transport", "sse")
                        .gauge().value()).isEqualTo(1);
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
                assertThat(output.getAll()).contains("Whiteboard operation failed; inspect operational metrics");
                assertThat(cluster.a().getBean(MeterRegistry.class).get("whiteboard.events.committed").counter().count()).isEqualTo(1);
                assertThat(cluster.a().getBean(MeterRegistry.class).get("whiteboard.operation")
                        .tags("operation", "durable_notice", "outcome", "failure").timer().count()).isEqualTo(1);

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
                try (EventStream stream = new EventStream(response.body());
                        PresenceClient presence = openPresence(client, boardB, access)) {
                    stream.expectReady("B");
                    presence.send("{\"type\":\"join\"}");
                    presence.next("joined");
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
                    assertThat(presence.closed()).isEqualTo(1008);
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

    private void withCluster(int accessSeconds, ClusterScenario scenario, String... properties) throws Exception {
        String channel = "whiteboard:test:" + UUID.randomUUID();
        String jwtKey = Base64.getEncoder().encodeToString(new SecureRandom().generateSeed(32));
        try (PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");
                GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
                        .withExposedPorts(6379)) {
            postgres.start();
            redis.start();
            try (ConfigurableApplicationContext a = startInstance(postgres, redis, channel, jwtKey, accessSeconds, properties);
                    ConfigurableApplicationContext b = startInstance(postgres, redis, channel, jwtKey, accessSeconds, properties)) {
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
            String channel, String jwtKey, int accessSeconds, String... properties) {
        var settings = new ArrayList<>(List.of(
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
                "--WHITEBOARD_LEE_PASSWORD=" + StrokeSaveReloadTest.LEE_PASSWORD));
        settings.addAll(List.of(properties));
        return new SpringApplicationBuilder(WhiteboardApplication.class, CatchUpTestConfiguration.class)
                .run(settings.toArray(String[]::new));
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

    private URI presenceUri(URI board) {
        return URI.create("ws://" + board.getRawAuthority() + board.getPath() + "/presence");
    }

    private WebSocket.Builder presenceSocket(HttpClient browser, String cookie, String origin) {
        var builder = browser.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(5));
        if (cookie != null) {
            builder.header("Cookie", cookie);
        }
        if (origin != null) {
            builder.header("Origin", origin);
        }
        return builder;
    }

    private void assertPresenceRejected(HttpClient browser, URI board, String cookie, String origin, int status) {
        assertThatThrownBy(() -> presenceSocket(browser, cookie, origin)
                .buildAsync(presenceUri(board), new WebSocket.Listener() { }).get(5, TimeUnit.SECONDS))
                .cause().isInstanceOfSatisfying(WebSocketHandshakeException.class,
                        failure -> assertThat(failure.getResponse().statusCode()).as("handshake status").isEqualTo(status));
    }

    private PresenceClient openPresence(HttpClient browser, URI board, String cookie) throws Exception {
        var listener = new PresenceClient();
        listener.socket = presenceSocket(browser, cookie, "http://" + board.getRawAuthority())
                .buildAsync(presenceUri(board), listener).get(5, TimeUnit.SECONDS);
        return listener;
    }

    private static final class PresenceClient implements WebSocket.Listener, AutoCloseable {

        private static final JsonMapper JSON = JsonMapper.builder().build();
        private final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
        private final CompletableFuture<Integer> closeCode = new CompletableFuture<>();
        private final StringBuilder incoming = new StringBuilder();
        private WebSocket socket;

        @Override
        public CompletionStage<?> onText(WebSocket connection, CharSequence data, boolean last) {
            incoming.append(data);
            if (last) {
                messages.add(incoming.toString());
                incoming.setLength(0);
            }
            connection.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket connection, int statusCode, String reason) {
            closeCode.complete(statusCode);
            return null;
        }

        @Override
        public void onError(WebSocket connection, Throwable error) {
            closeCode.completeExceptionally(error);
        }

        void send(String message) throws Exception {
            socket.sendText(message, true).get(5, TimeUnit.SECONDS);
        }

        JsonNode next(String type) throws InterruptedException {
            return awaitMessage(type, payload -> true, Duration.ofSeconds(5));
        }

        JsonNode awaitSnapshot(Predicate<JsonNode> matches, Duration timeout) throws InterruptedException {
            return awaitMessage("snapshot", matches, timeout);
        }

        private JsonNode awaitMessage(String type, Predicate<JsonNode> matches, Duration timeout)
                throws InterruptedException {
            long deadline = System.nanoTime() + timeout.toNanos();
            while (true) {
                String message = messages.poll(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
                assertThat(message).as("presence message %s", type).isNotNull();
                JsonNode payload = JsonMapper.builder().build().readTree(message);
                if (type.equals(payload.path("type").asText()) && matches.test(payload)) {
                    return payload;
                }
            }
        }

        int closed() throws Exception {
            return closeCode.get(10, TimeUnit.SECONDS);
        }

        void disconnect() throws Exception {
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "").get(5, TimeUnit.SECONDS);
            assertThat(closed()).isEqualTo(WebSocket.NORMAL_CLOSURE);
        }

        @Override
        public void close() {
            socket.abort();
        }
    }

    private static final class StalledPresenceReader implements AutoCloseable {

        private final Socket socket = new Socket();

        StalledPresenceReader(URI board, String cookie) throws IOException {
            try {
                socket.setReceiveBufferSize(1024);
                socket.connect(new InetSocketAddress(board.getHost(), board.getPort()), 5_000);
                socket.setSoTimeout(5_000);
                String key = Base64.getEncoder().encodeToString(new SecureRandom().generateSeed(16));
                var output = socket.getOutputStream();
                output.write(("GET " + board.getPath() + "/presence HTTP/1.1\r\n"
                        + "Host: " + board.getRawAuthority() + "\r\n"
                        + "Origin: " + board.getScheme() + "://" + board.getRawAuthority() + "\r\n"
                        + "Cookie: " + cookie + "\r\n"
                        + "Upgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\n"
                        + "Sec-WebSocket-Key: " + key + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                var headers = new ByteArrayOutputStream();
                var input = socket.getInputStream();
                int tail = 0;
                while (tail != 0x0d0a0d0a && headers.size() < 8192) {
                    int next = input.read();
                    if (next < 0) break;
                    headers.write(next);
                    tail = (tail << 8) | next;
                }
                assertThat(headers.toString(StandardCharsets.US_ASCII)).startsWith("HTTP/1.1 101");
                byte[] join = "{\"type\":\"join\"}".getBytes(StandardCharsets.UTF_8);
                byte[] mask = new SecureRandom().generateSeed(4);
                output.write(0x81);
                output.write(0x80 | join.length);
                output.write(mask);
                for (int index = 0; index < join.length; index++) {
                    output.write(join[index] ^ mask[index % mask.length]);
                }
                // Read only the upgrade headers; stop draining the underlying TCP socket.
            } catch (IOException | RuntimeException | AssertionError failure) {
                socket.close();
                throw failure;
            }
        }

        @Override
        public void close() throws IOException {
            socket.close();
        }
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
        WebServerFactoryCustomizer<TomcatServletWebServerFactory> tinySendBuffer(
                @Value("${whiteboard.test.socket-send-buffer:0}") int sendBuffer) {
            return factory -> {
                if (sendBuffer > 0) {
                    factory.addConnectorCustomizers(connector ->
                            assertThat(connector.setProperty("socket.txBufSize", Integer.toString(sendBuffer))).isTrue());
                }
            };
        }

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
