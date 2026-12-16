package dev.whiteboard.board;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import dev.whiteboard.support.AccountTestClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "whiteboard.auth.provision-demo=true", "whiteboard.auth.secure-cookies=false",
    "WHITEBOARD_MAYA_PASSWORD=capacity-replay-maya-902", "WHITEBOARD_LEE_PASSWORD=capacity-replay-lee-902",
    "logging.level.root=WARN", "spring.datasource.hikari.maximum-pool-size=4"
})
@Import(LargeReplayCapacityTest.Database.class)
@EnabledIfSystemProperty(named = "whiteboard.measureLargeReplay", matches = "true")
@Timeout(600)
class LargeReplayCapacityTest {

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class Database {
        @org.springframework.context.annotation.Bean
        @org.springframework.boot.testcontainers.service.connection.ServiceConnection
        org.testcontainers.postgresql.PostgreSQLContainer postgres() {
            var database = new org.testcontainers.postgresql.PostgreSQLContainer("postgres:17");
            database.withCreateContainerCmdModifier(cmd -> cmd.getHostConfig()
                    .withMemory(768L * 1024 * 1024).withNanoCPUs(2_000_000_000L));
            return database;
        }
    }

    @Autowired private JdbcTemplate jdbc;
    @Autowired private BoardEventStore events;
    @Autowired private BoardSnapshotStore snapshots;
    @LocalServerPort private int port;

    @Test
    void comparesOneHundredThousandEventsWithAnEquivalentSnapshotAndHttpResponse() throws Exception {
        int visible = Integer.getInteger("whiteboard.replay.visibleObjects", 100_000);
        assertThat(visible).isIn(1_000, 100_000);
        UUID fullId = seed();
        UUID snapshotId = seed();
        var full = events.findBoardStrokes(fullId, "maya", null).orElseThrow();
        assertThat(full.eventSequences()).hasSize(100_000);
        String expected = JsonMapper.builder().build().writeValueAsString(full.shapes());
        long started = System.nanoTime();
        snapshots.generate(snapshotId, 99_000, 1_000);
        double snapshotCreationMs = (System.nanoTime() - started) / 1_000_000.0;
        var restored = events.findBoardStrokes(snapshotId, "maya", null).orElseThrow();
        assertThat(restored.eventSequences()).hasSize(1_000);
        assertThat(JsonMapper.builder().build().writeValueAsString(restored.shapes())).isEqualTo(expected);
        assertThat(restored.headSequence()).isEqualTo(100_000);
        List<Double> fullTimes = new ArrayList<>();
        List<Double> snapshotTimes = new ArrayList<>();
        List<Double> fullHttp = new ArrayList<>();
        List<Double> snapshotHttp = new ArrayList<>();
        var accounts = new AccountTestClient();
        URI fullUri = URI.create("http://localhost:" + port + "/boards/" + fullId);
        URI snapshotUri = URI.create("http://localhost:" + port + "/boards/" + snapshotId);
        String cookie = accounts.accessCookie(fullUri, "maya", "capacity-replay-maya-902");
        try (HttpClient client = HttpClient.newHttpClient()) {
            for (int sample = -2; sample < 7; sample++) {
                if (sample % 2 == 0) {
                    measure(fullId, fullUri, client, cookie, sample >= 0 ? fullTimes : null, sample >= 0 ? fullHttp : null);
                    measure(snapshotId, snapshotUri, client, cookie, sample >= 0 ? snapshotTimes : null, sample >= 0 ? snapshotHttp : null);
                } else {
                    measure(snapshotId, snapshotUri, client, cookie, sample >= 0 ? snapshotTimes : null, sample >= 0 ? snapshotHttp : null);
                    measure(fullId, fullUri, client, cookie, sample >= 0 ? fullTimes : null, sample >= 0 ? fullHttp : null);
                }
            }
        }
        System.out.printf(Locale.ROOT,
                "P09-LARGE-REPLAY events=100000 visible_objects=%d full_event_rows=100000 snapshot_sequence=99000 "
                        + "snapshot_tail_rows=1000 warmup_pairs=2 samples=7 order=alternating equality=true snapshot_creation_ms=%.3f "
                        + "full_replay_p50_ms=%.3f full_replay_p95_ms=%.3f snapshot_replay_p50_ms=%.3f snapshot_replay_p95_ms=%.3f "
                        + "full_http_p50_ms=%.3f full_http_p95_ms=%.3f snapshot_http_p50_ms=%.3f snapshot_http_p95_ms=%.3f jvm_max_mb=%d%n",
                visible, snapshotCreationMs, percentile(fullTimes, .5), percentile(fullTimes, .95), percentile(snapshotTimes, .5), percentile(snapshotTimes, .95),
                percentile(fullHttp, .5), percentile(fullHttp, .95), percentile(snapshotHttp, .5), percentile(snapshotHttp, .95),
                Runtime.getRuntime().maxMemory() / (1024 * 1024));
    }

    private void measure(UUID id, URI uri, HttpClient client, String cookie, List<Double> replay, List<Double> http) throws Exception {
        long started = System.nanoTime();
        var drawing = events.findBoardStrokes(id, "maya", null).orElseThrow();
        double duration = (System.nanoTime() - started) / 1_000_000.0;
        assertThat(drawing.shapes()).hasSize(Integer.getInteger("whiteboard.replay.visibleObjects", 100_000));
        started = System.nanoTime();
        var response = client.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30)).header("Cookie", cookie).GET().build(),
                HttpResponse.BodyHandlers.discarding());
        double httpDuration = (System.nanoTime() - started) / 1_000_000.0;
        assertThat(response.statusCode()).isEqualTo(200);
        if (replay != null) {
            replay.add(duration);
            http.add(httpDuration);
        }
    }

    private UUID seed() {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO whiteboard.boards (id, last_sequence) VALUES (?, 100000)", id);
        jdbc.update("""
                INSERT INTO whiteboard.board_memberships (board_id, account_id, role)
                SELECT ?, id, 'EDITOR' FROM whiteboard.accounts WHERE username = 'maya'
                """, id);
        if (Integer.getInteger("whiteboard.replay.visibleObjects", 100_000) == 1_000) {
            jdbc.update("""
                    INSERT INTO whiteboard.board_events (board_id, sequence, event_type, payload, schema_version)
                    SELECT ?, sample, CASE WHEN sample <= 1000 THEN 'ShapeCreated' ELSE 'ShapeMoved' END,
                        CASE WHEN sample <= 1000 THEN jsonb_build_object(
                            'id', md5('shape' || sample::text)::uuid, 'kind', 'RECTANGLE', 'x', sample, 'y', sample % 100,
                            'data', jsonb_build_object('width', 20, 'height', 10, 'color', '#123456'))
                        ELSE jsonb_build_object('id', md5('shape' || (((sample - 1) % 1000) + 1)::text)::uuid,
                            'x', sample, 'y', sample % 100) END, 2
                    FROM generate_series(1, 100000) sample
                    """, id);
        } else {
        jdbc.update("""
                INSERT INTO whiteboard.board_events (board_id, sequence, event_type, payload, schema_version)
                SELECT ?, sample, 'StrokeAdded', jsonb_build_object(
                    'points', jsonb_build_array(jsonb_build_object('x', sample, 'y', sample % 100)), 'color', '#123456', 'width', 2), 1
                FROM generate_series(1, 100000) sample
                """, id);
        }
        return id;
    }

    private double percentile(List<Double> values, double p) {
        return values.stream().sorted().toList().get((int) Math.ceil(values.size() * p) - 1);
    }
}
