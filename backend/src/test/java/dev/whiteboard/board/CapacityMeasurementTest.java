package dev.whiteboard.board;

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
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.LongStream;

import dev.whiteboard.WhiteboardApplication;
import dev.whiteboard.support.AccountTestClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Small self-checking baseline. Scale and failure workloads must retain the same correctness checks. */
@EnabledIfSystemProperty(named = "whiteboard.measureCapacity", matches = "true")
@Timeout(240)
class CapacityMeasurementTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int BOARDS = 3;
    private static final int REPETITIONS = 3;
    private static final int EVENTS_PER_BOARD = 4;
    private static final long SEED = 901;
    private final AccountTestClient accounts = new AccountTestClient();

    @Test
    void measuresASeededThreeInstanceWorkloadAndVerifiesEveryDrawing() throws Exception {
        String signingKey = Base64.getEncoder().encodeToString(new SecureRandom().generateSeed(32));
        String channel = "whiteboard:capacity:" + UUID.randomUUID();
        try (PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");
                GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379)) {
            postgres.withCreateContainerCmdModifier(cmd -> cmd.getHostConfig().withMemory(512L * 1024 * 1024).withNanoCPUs(2_000_000_000L));
            redis.withCreateContainerCmdModifier(cmd -> cmd.getHostConfig().withMemory(256L * 1024 * 1024).withNanoCPUs(1_000_000_000L));
            postgres.start();
            redis.start();
            try (var a = start(postgres, redis, channel, signingKey);
                    var b = start(postgres, redis, channel, signingKey);
                    var c = start(postgres, redis, channel, signingKey);
                    HttpClient observers = HttpClient.newHttpClient();
                    var workers = Executors.newVirtualThreadPerTaskExecutor()) {
                var apps = List.of(a, b, c);
                JdbcTemplate jdbc = a.getBean(JdbcTemplate.class);
                List<BoardLoad> loads = new ArrayList<>();
                try {
                    for (int board = 0; board < BOARDS; board++) {
                        UUID id = identity("board-" + board);
                        jdbc.update("INSERT INTO whiteboard.boards (id) VALUES (?)", id);
                        jdbc.update("""
                                INSERT INTO whiteboard.board_memberships (board_id, account_id, role)
                                SELECT ?, id, CASE username WHEN 'maya' THEN 'EDITOR' ELSE 'VIEWER' END
                                FROM whiteboard.accounts WHERE username IN ('maya', 'lee')
                                """, id);
                        var load = new BoardLoad(id, board, apps, observers);
                        loads.add(load);
                        load.write(0); // One warmup event per board, excluded from the measured repetitions.
                        load.converge(1);
                    }
                    System.out.printf(Locale.ROOT,
                            "P09-BASELINE seed=%d instances=3 boards=%d sse_connections=%d workers=%d repetitions=%d events_per_board=%d "
                                    + "pool_max_per_app=4 pg_cpu=2 pg_memory_mb=512 redis_cpu=1 redis_memory_mb=256 "
                                    + "apps=shared_test_jvm processors=%d jvm_max_mb=%d proxy=none presence=not_generated%n",
                            SEED, BOARDS, BOARDS * 3, BOARDS, REPETITIONS, EVENTS_PER_BOARD,
                            Runtime.getRuntime().availableProcessors(), Runtime.getRuntime().maxMemory() / (1024 * 1024));
                    for (int repetition = 0; repetition < REPETITIONS; repetition++) {
                        List<Long> http = Collections.synchronizedList(new ArrayList<>());
                        List<Long> visible = Collections.synchronizedList(new ArrayList<>());
                        int first = 1 + repetition * EVENTS_PER_BOARD;
                        long started = System.nanoTime();
                        List<java.util.concurrent.Future<?>> pending = new ArrayList<>();
                        for (BoardLoad load : loads) {
                            pending.add(workers.submit(() -> {
                                for (int event = first; event < first + EVENTS_PER_BOARD; event++) {
                                    long requestStart = System.nanoTime();
                                    load.write(event);
                                    http.add(System.nanoTime() - requestStart);
                                    load.converge(event + 1L);
                                    visible.add(System.nanoTime() - requestStart);
                                }
                                return null;
                            }));
                        }
                        for (var job : pending) {
                            job.get(30, TimeUnit.SECONDS);
                        }
                        double seconds = (System.nanoTime() - started) / 1_000_000_000.0;
                        assertThat(http).hasSize(BOARDS * EVENTS_PER_BOARD);
                        System.out.printf(Locale.ROOT,
                                "P09-BASELINE repetition=%d committed=%d errors=0 seconds=%.3f achieved_events_per_second=%.3f "
                                        + "http_cycle_p50_ms=%.3f http_cycle_p95_ms=%.3f http_cycle_p99_ms=%.3f request_to_all_watchers_p95_ms=%.3f%n",
                                repetition + 1, http.size(), seconds, http.size() / seconds,
                                percentile(http, 0.50), percentile(http, 0.95), percentile(http, 0.99), percentile(visible, 0.95));
                    }
                    for (BoardLoad load : loads) {
                        verifyReplay(load, a, jdbc, 1L + REPETITIONS * EVENTS_PER_BOARD);
                    }
                    long failureStart = System.nanoTime();
                    for (BoardLoad load : loads) {
                        load.streams.getFirst().close();
                    }
                    a.close();
                    for (BoardLoad load : loads) {
                        load.streams.set(0, load.watchers.getFirst().reconnectTo(load.endpoints.get(1)).get(5, TimeUnit.SECONDS));
                        load.write(13); // Routes to surviving instance B.
                        load.converge(14);
                    }
                    System.out.printf(Locale.ROOT,
                            "P09-FAILURE scenario=instance_stop affected_watchers=3 recovery_ms=%.3f committed_after_stop=3%n",
                            (System.nanoTime() - failureStart) / 1_000_000.0);
                    failureStart = System.nanoTime();
                    redis.getDockerClient().pauseContainerCmd(redis.getContainerId()).exec();
                    try {
                        for (BoardLoad load : loads) {
                            load.write(14); // Routes to C while Redis is paused; catch-up must repair delivery.
                            load.converge(15);
                        }
                        System.out.printf(Locale.ROOT,
                                "P09-FAILURE scenario=redis_pause recovery_ms=%.3f committed_while_paused=3%n",
                                (System.nanoTime() - failureStart) / 1_000_000.0);
                    } finally {
                        redis.getDockerClient().unpauseContainerCmd(redis.getContainerId()).exec();
                    }
                    for (BoardLoad load : loads) {
                        verifyReplay(load, b, b.getBean(JdbcTemplate.class), 15);
                    }
                } finally {
                    for (BoardLoad load : loads) {
                        load.close();
                    }
                }
            }
        }
    }

    private void verifyReplay(BoardLoad load, ConfigurableApplicationContext app, JdbcTemplate jdbc, long expected) throws Exception {
        jdbc.update("DELETE FROM whiteboard.board_snapshots WHERE board_id = ?", load.id);
        assertThat(jdbc.queryForList("SELECT sequence FROM whiteboard.board_events WHERE board_id = ? ORDER BY sequence",
                Long.class, load.id)).containsExactlyElementsOf(LongStream.rangeClosed(1, expected).boxed().toList());
        assertThat(jdbc.queryForObject("SELECT last_sequence FROM whiteboard.boards WHERE id = ?", Long.class, load.id)).isEqualTo(expected);
        BoardEventStore store = app.getBean(BoardEventStore.class);
        var full = store.findBoardStrokes(load.id, "maya", null).orElseThrow();
        app.getBean(BoardSnapshotStore.class).generate(load.id, expected - 1, 1);
        var snapshot = store.findBoardStrokes(load.id, "maya", null).orElseThrow();
        assertThat(JSON.<JsonNode>valueToTree(snapshot.shapes())).isEqualTo(JSON.<JsonNode>valueToTree(full.shapes()));
        assertThat(full.eventSequences()).hasSize((int) expected);
        assertThat(snapshot.eventSequences()).containsExactly(expected);
        for (BoardWatcher watcher : load.watchers) {
            var drawing = watcher.state().get(5, TimeUnit.SECONDS);
            assertThat(drawing.cursor()).isEqualTo(expected);
            assertThat(JSON.<JsonNode>valueToTree(drawing.shapes())).isEqualTo(JSON.<JsonNode>valueToTree(full.shapes()));
        }
        List<Long> fullTimes = new ArrayList<>();
        List<Long> snapshotTimes = new ArrayList<>();
        for (int sample = 0; sample < 15; sample++) {
            // Delete/recreate outside measured reads. This small baseline uses full-first read order.
            jdbc.update("DELETE FROM whiteboard.board_snapshots WHERE board_id = ?", load.id);
            long started = System.nanoTime();
            var read = store.findBoardStrokes(load.id, "maya", null).orElseThrow();
            fullTimes.add(System.nanoTime() - started);
            assertThat(read.eventSequences()).hasSize((int) expected);
            app.getBean(BoardSnapshotStore.class).generate(load.id, expected - 1, 1);
            started = System.nanoTime();
            var restored = store.findBoardStrokes(load.id, "maya", null).orElseThrow();
            snapshotTimes.add(System.nanoTime() - started);
            assertThat(restored.eventSequences()).containsExactly(expected);
            assertThat(JSON.<JsonNode>valueToTree(restored.shapes())).isEqualTo(JSON.<JsonNode>valueToTree(full.shapes()));
        }
        System.out.printf(Locale.ROOT,
                "P09-REPLAY board_index=%d events=%d full_rows=%d snapshot_tail_rows=1 samples=15 "
                        + "full_p50_ms=%.3f snapshot_p50_ms=%.3f equality=true%n",
                load.index, expected, expected, percentile(fullTimes, 0.5), percentile(snapshotTimes, 0.5));
    }

    private ConfigurableApplicationContext start(PostgreSQLContainer postgres, GenericContainer<?> redis, String channel, String key) {
        return new SpringApplicationBuilder(WhiteboardApplication.class).run(
                "--server.port=0", "--server.shutdown=immediate", "--spring.profiles.active=redis",
                "--spring.datasource.url=" + postgres.getJdbcUrl(), "--spring.datasource.username=" + postgres.getUsername(),
                "--spring.datasource.password=" + postgres.getPassword(), "--spring.datasource.hikari.maximum-pool-size=4",
                "--spring.data.redis.host=" + redis.getHost(), "--spring.data.redis.port=" + redis.getMappedPort(6379),
                "--whiteboard.auth.jwt-key=" + key, "--whiteboard.auth.access-seconds=600", "--whiteboard.auth.secure-cookies=false",
                "--whiteboard.auth.provision-demo=true", "--WHITEBOARD_MAYA_PASSWORD=" + StrokeSaveReloadTest.MAYA_PASSWORD,
                "--WHITEBOARD_LEE_PASSWORD=" + StrokeSaveReloadTest.LEE_PASSWORD, "--whiteboard.notices.redis-channel=" + channel,
                "--whiteboard.limits.enabled=true", "--logging.level.root=WARN");
    }

    private URI uri(ConfigurableApplicationContext app, UUID board) {
        return URI.create("http://localhost:" + app.getEnvironment().getRequiredProperty("local.server.port") + "/boards/" + board);
    }

    private static UUID identity(String value) {
        return UUID.nameUUIDFromBytes((SEED + ":" + value).getBytes(StandardCharsets.UTF_8));
    }

    private static double percentile(List<Long> values, double quantile) {
        List<Long> sorted = values.stream().sorted().toList();
        return sorted.get(Math.max(0, (int) Math.ceil(sorted.size() * quantile) - 1)) / 1_000_000.0;
    }

    private final class BoardLoad implements AutoCloseable {
        private final UUID id;
        private final int index;
        private final List<BoardWatcher> watchers = new ArrayList<>();
        private final List<BoardWatcher.Subscription> streams = new ArrayList<>();
        private final List<HttpClient> writers = new ArrayList<>();
        private final List<URI> endpoints = new ArrayList<>();

        BoardLoad(UUID id, int index, List<ConfigurableApplicationContext> apps, HttpClient observers) throws Exception {
            this.id = id;
            this.index = index;
            try {
                for (var app : apps) {
                    URI endpoint = uri(app, id);
                    endpoints.add(endpoint);
                    accounts.accessCookie(endpoint, "maya", StrokeSaveReloadTest.MAYA_PASSWORD);
                    writers.add(HttpClient.newBuilder().cookieHandler(new CookieManager()).build());
                    var watcher = new BoardWatcher(observers, endpoint,
                            accounts.accessCookie(endpoint, "lee", StrokeSaveReloadTest.LEE_PASSWORD));
                    watchers.add(watcher);
                    streams.add(watcher.connect());
                }
            } catch (Exception exception) {
                close();
                throw exception;
            }
        }

        void write(int event) throws Exception {
            int instance = event % endpoints.size();
            URI endpoint = endpoints.get(instance);
            HttpClient client = writers.get(instance);
            String access = accounts.accessCookie(endpoint, "maya", StrokeSaveReloadTest.MAYA_PASSWORD);
            var read = client.send(HttpRequest.newBuilder(endpoint).header("Cookie", access).GET().build(),
                    HttpResponse.BodyHandlers.discarding());
            assertThat(read.statusCode()).isEqualTo(200);
            String payload;
            String path;
            if (event % 2 == 0) {
                path = "/strokes";
                payload = "{\"points\":[{\"x\":%d,\"y\":%d}],\"color\":\"#123456\",\"width\":2}".formatted(event, index);
            } else {
                path = "/shape-edits";
                payload = "{\"type\":\"ShapeCreated\",\"id\":\"%s\",\"kind\":\"RECTANGLE\",\"x\":%d,\"y\":%d,"
                        + "\"width\":20,\"height\":10,\"color\":\"#123456\"}";
                payload = payload.formatted(identity(index + ":shape:" + event), event, index);
            }
            var response = client.send(HttpRequest.newBuilder(URI.create(endpoint + path)).timeout(Duration.ofSeconds(5))
                    .header("Cookie", access).header("X-CSRF-TOKEN", read.headers().firstValue("X-CSRF-TOKEN").orElseThrow())
                    .header("Idempotency-Key", identity(index + ":event:" + event).toString()).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload)).build(), HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).as("board %s event %s response %s", index, event, response.body()).isEqualTo(201);
            assertThat(JSON.readTree(response.body()).path("sequence").asLong()).isEqualTo(event + 1L);
        }

        void converge(long expected) {
            await().pollInterval(Duration.ofMillis(5)).atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
                for (var watcher : watchers) {
                    assertThat(watcher.state().get(1, TimeUnit.SECONDS).cursor()).isEqualTo(expected);
                }
            });
        }

        @Override
        public void close() throws java.io.IOException {
            java.io.IOException failure = null;
            for (var stream : streams) {
                try {
                    stream.close();
                } catch (java.io.IOException exception) {
                    failure = exception;
                }
            }
            watchers.forEach(BoardWatcher::close);
            writers.forEach(HttpClient::close);
            if (failure != null) {
                throw failure;
            }
        }
    }
}
