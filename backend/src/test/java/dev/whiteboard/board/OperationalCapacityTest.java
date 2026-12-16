package dev.whiteboard.board;

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import dev.whiteboard.WhiteboardApplication;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Isolated app processes plus a real proxy; the Python driver verifies every simulated client's projection. */
@EnabledIfSystemProperty(named = "whiteboard.measureOperationalCapacity", matches = "true")
@org.junit.jupiter.api.condition.EnabledOnOs(org.junit.jupiter.api.condition.OS.LINUX)
@Timeout(900)
class OperationalCapacityTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String PASSWORD = "capacity-fixture-passphrase-902";

    @Test
    void measuresProxyCapacityPresenceAndFailureRecovery() throws Exception {
        Path output = Path.of("target/capacity").toAbsolutePath();
        Files.createDirectories(output);
        int boards = Integer.getInteger("whiteboard.capacity.boards", 32);
        int connections = Integer.getInteger("whiteboard.capacity.connections", 1000);
        int rate = Integer.getInteger("whiteboard.capacity.rate", 200);
        int seconds = Integer.getInteger("whiteboard.capacity.seconds", 8);
        assertThat(boards).isBetween(1, 100);
        assertThat(connections).isBetween(boards, 1500);
        assertThat(rate).isBetween(1, boards * 20);
        assertThat(seconds).isBetween(2, 60);
        List<Process> apps = new ArrayList<>();
        try (PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");
                GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379)) {
            postgres.withCommand("postgres", "-c", "track_commit_timestamp=on");
            postgres.withCreateContainerCmdModifier(cmd -> cmd.getHostConfig().withMemory(768L * 1024 * 1024).withNanoCPUs(2_000_000_000L));
            redis.withCreateContainerCmdModifier(cmd -> cmd.getHostConfig().withMemory(256L * 1024 * 1024).withNanoCPUs(1_000_000_000L));
            postgres.start();
            redis.start();
            String key = Base64.getEncoder().encodeToString(new java.security.SecureRandom().generateSeed(32));
            List<Integer> ports = new ArrayList<>();
            try {
                for (int instance = 0; instance < 3; instance++) {
                    int port = port();
                    ports.add(port);
                    Process app = startApp(postgres, redis, key, port, output.resolve("app-" + instance + ".log"));
                    apps.add(app);
                    try (HttpClient health = HttpClient.newHttpClient()) {
                        await().atMost(Duration.ofSeconds(90)).ignoreExceptionsInstanceOf(java.io.IOException.class).untilAsserted(() -> {
                            assertThat(app.isAlive()).as("child application alive; inspect its private test log").isTrue();
                            assertThat(health.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/actuator/health"))
                                    .timeout(Duration.ofSeconds(2)).GET().build(), HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(200);
                        });
                    }
                }
                JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
                List<String> ids = new ArrayList<>();
                for (int board = 0; board < boards; board++) {
                    String username = "bench%03d".formatted(board);
                    UUID account = UUID.nameUUIDFromBytes(username.getBytes(StandardCharsets.UTF_8));
                    UUID id = UUID.nameUUIDFromBytes(("board:902:" + board).getBytes(StandardCharsets.UTF_8));
                    jdbc.update("""
                            INSERT INTO whiteboard.accounts (id, username, password_hash)
                            SELECT ?, ?, password_hash FROM whiteboard.accounts WHERE username = 'maya'
                            """, account, username);
                    jdbc.update("INSERT INTO whiteboard.boards (id) VALUES (?)", id);
                    jdbc.update("INSERT INTO whiteboard.board_memberships (board_id, account_id, role) VALUES (?, ?, 'EDITOR')", id, account);
                    jdbc.update("""
                            INSERT INTO whiteboard.board_memberships (board_id, account_id, role)
                            SELECT ?, id, 'VIEWER' FROM whiteboard.accounts WHERE username = 'lee'
                            """, id);
                    ids.add(id.toString());
                }
                int proxyPort = port();
                String upstreams = ports.stream().map(port -> "server 127.0.0.1:" + port + " max_fails=3 fail_timeout=2s;")
                        .collect(java.util.stream.Collectors.joining("\n"));
                String config = """
                        error_log /dev/stderr notice;
                        worker_processes 2;
                        worker_rlimit_nofile 65536;
                        events { worker_connections 16384; }
                        http {
                          access_log off;
                          map $http_upgrade $connection_upgrade { default upgrade; '' ''; }
                          upstream apps { %s keepalive 64; }
                          server {
                            listen 127.0.0.1:%d;
                            location / {
                              proxy_pass http://apps;
                              proxy_http_version 1.1;
                              proxy_set_header Host $http_host;
                              proxy_set_header Upgrade $http_upgrade;
                              proxy_set_header Connection $connection_upgrade;
                              proxy_buffering off;
                              proxy_connect_timeout 3s;
                              proxy_read_timeout 90s;
                              add_header X-Bench-Upstream $upstream_addr always;
                            }
                          }
                        }
                        """.formatted(upstreams, proxyPort);
                try (GenericContainer<?> proxy = new GenericContainer<>(DockerImageName.parse("nginx:1.28-alpine"))
                        .withNetworkMode("host")
                        .withCopyToContainer(Transferable.of(config), "/etc/nginx/nginx.conf")
                        .waitingFor(org.testcontainers.containers.wait.strategy.Wait.forLogMessage(".*start worker processes.*", 1))) {
                    proxy.withCreateContainerCmdModifier(cmd -> cmd.getHostConfig().withMemory(128L * 1024 * 1024).withNanoCPUs(1_000_000_000L)
                            .withUlimits(List.of(new com.github.dockerjava.api.model.Ulimit("nofile", 65536L, 65536L))));
                    proxy.start();
                    Path fixture = output.resolve("fixture.json");
                    Path report = output.resolve("report.json");
                    Files.deleteIfExists(report);
                    Files.writeString(fixture, JSON.writeValueAsString(Map.of(
                            "proxy", "http://127.0.0.1:" + proxyPort, "boards", ids, "connections", connections,
                            "rate", rate, "seconds", seconds, "pids", apps.stream().map(Process::pid).toList(),
                            "redis", redis.getContainerId(), "report", report.toString(),
                            "containers", List.of(postgres.getContainerId(), redis.getContainerId(), proxy.getContainerId()),
                            "description", "3 child JVMs each -Xmx512m ActiveProcessorCount=2 pool=12; pg=2CPU/768MiB redis=1CPU/256MiB nginx=1CPU/128MiB; same host")));
                    var command = new ProcessBuilder("python3", "../ops/capacity/workload.py", fixture.toString())
                            .redirectErrorStream(true).redirectOutput(output.resolve("driver.log").toFile());
                    command.environment().put("WHITEBOARD_BENCH_PASSWORD", PASSWORD);
                    Process driver = command.start();
                    try {
                        assertThat(driver.waitFor(600, TimeUnit.SECONDS)).as("bounded workload finished").isTrue();
                        assertThat(driver.exitValue()).as("capacity driver verified every observer").isZero();
                    } finally {
                        driver.descendants().forEach(ProcessHandle::destroyForcibly);
                        driver.destroyForcibly();
                        Files.writeString(output.resolve("proxy.log"), proxy.getLogs());
                    }
                    try (var lines = Files.lines(output.resolve("driver.log"))) {
                        lines.filter(line -> line.startsWith("P09-")).forEach(System.out::println);
                    }
                    JsonNode result = JSON.readTree(Files.readString(report));
                    assertThat(result.path("projections_equal").asBoolean()).isTrue();
                    assertThat(result.path("verified_observers").asInt()).isEqualTo(connections);
                    long total = 0;
                    for (String id : ids) {
                        UUID board = UUID.fromString(id);
                        long expected = result.path("heads").path(id).asLong();
                        total += expected;
                        var summary = jdbc.queryForMap("""
                                SELECT count(*) AS count, count(DISTINCT sequence) AS distinct_count,
                                    min(sequence) AS first, max(sequence) AS last, count(DISTINCT request_key) AS keys
                                FROM whiteboard.board_events WHERE board_id = ?
                                """, board);
                        assertThat(((Number) summary.get("count")).longValue()).isEqualTo(expected);
                        assertThat(((Number) summary.get("distinct_count")).longValue()).isEqualTo(expected);
                        assertThat(((Number) summary.get("keys")).longValue()).isEqualTo(expected);
                        assertThat(((Number) summary.get("first")).longValue()).isEqualTo(1);
                        assertThat(((Number) summary.get("last")).longValue()).isEqualTo(expected);
                        assertThat(jdbc.queryForObject("SELECT last_sequence FROM whiteboard.boards WHERE id = ?", Long.class, board)).isEqualTo(expected);
                    }
                    assertThat(total).isEqualTo(result.path("acknowledged").asLong());
                    Files.deleteIfExists(fixture);
                    System.out.println("P09-OPERATIONAL verified_sql_events=" + total + " report=backend/target/capacity/report.json");
                }
            } finally {
                if (Boolean.TRUE.equals(redis.getDockerClient().inspectContainerCmd(redis.getContainerId()).exec().getState().getPaused())) {
                    redis.getDockerClient().unpauseContainerCmd(redis.getContainerId()).exec();
                }
                for (Process app : apps) {
                    app.destroy();
                    if (!app.waitFor(10, TimeUnit.SECONDS)) {
                        app.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
                    }
                }
            }
        }
    }

    private Process startApp(PostgreSQLContainer postgres, GenericContainer<?> redis, String key, int port, Path log) throws Exception {
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin/java").toString(),
                "-Xmx512m", "-XX:ActiveProcessorCount=2", "-cp", classpath, WhiteboardApplication.class.getName(),
                "--server.address=127.0.0.1", "--server.port=" + port, "--server.shutdown=immediate",
                "--server.tomcat.threads.max=128", "--spring.profiles.active=redis", "--spring.datasource.hikari.maximum-pool-size=12",
                "--whiteboard.auth.access-seconds=1800", "--whiteboard.auth.secure-cookies=false", "--whiteboard.auth.provision-demo=true",
                "--whiteboard.limits.enabled=true", "--logging.level.root=WARN");
        var environment = builder.environment();
        environment.put("SPRING_DATASOURCE_URL", postgres.getJdbcUrl());
        environment.put("SPRING_DATASOURCE_USERNAME", postgres.getUsername());
        environment.put("SPRING_DATASOURCE_PASSWORD", postgres.getPassword());
        environment.put("SPRING_DATA_REDIS_HOST", redis.getHost());
        environment.put("SPRING_DATA_REDIS_PORT", redis.getMappedPort(6379).toString());
        environment.put("WHITEBOARD_AUTH_JWT_KEY", key);
        environment.put("WHITEBOARD_MAYA_PASSWORD", PASSWORD);
        environment.put("WHITEBOARD_LEE_PASSWORD", PASSWORD);
        return builder.redirectErrorStream(true).redirectOutput(log.toFile()).start();
    }

    private int port() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
