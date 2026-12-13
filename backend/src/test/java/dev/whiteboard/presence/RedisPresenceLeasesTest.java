package dev.whiteboard.presence;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

import static dev.whiteboard.presence.RedisPresenceLeases.Status.APPLIED;
import static dev.whiteboard.presence.RedisPresenceLeases.Status.LIMIT_REACHED;
import static dev.whiteboard.presence.RedisPresenceLeases.Status.MISSING;
import static dev.whiteboard.presence.RedisPresenceLeases.Status.NOT_OWNER;
import static dev.whiteboard.presence.RedisPresenceLeases.Status.STALE_CONNECTION;
import static dev.whiteboard.presence.RedisPresenceLeases.Status.STALE_CURSOR;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class RedisPresenceLeasesTest {

    private static final String NAMESPACE = "whiteboard:test:presence";
    private static final RedisPresenceLeases.Cursor POSITION = new RedisPresenceLeases.Cursor(40, 60);

    @Test
    void takeoverFencesTheOldConnectionAndPreservesAnOrderedClear() {
        withRedis((instanceA, instanceB, redis) -> {
            UUID board = UUID.randomUUID();
            var maya = identity();
            var original = join(instanceA, board, maya);
            assertThat(instanceA.updateCursor(board, maya, original, 10, POSITION)).isEqualTo(APPLIED);

            var takeover = instanceB.resume(board, maya, original.leaseId());
            assertThat(takeover.status()).isEqualTo(APPLIED);
            var resumed = takeover.connection();
            assertThat(resumed.leaseId()).isEqualTo(original.leaseId());
            assertThat(resumed.generation()).isGreaterThan(original.generation());
            assertThat(instanceB.updateCursor(board, maya, resumed, 12, null)).isEqualTo(APPLIED);

            assertThat(instanceA.updateCursor(board, maya, original, 13, POSITION)).isEqualTo(STALE_CONNECTION);
            assertThat(instanceA.leave(board, maya, original)).isEqualTo(STALE_CONNECTION);
            assertThat(instanceB.updateCursor(board, maya, resumed, 11, POSITION)).isEqualTo(STALE_CURSOR);
            assertThat(instanceB.heartbeat(board, maya, resumed)).isEqualTo(APPLIED);
            assertThat(instanceA.snapshot(board).leases()).singleElement().satisfies(lease -> {
                assertThat(lease.leaseId()).isEqualTo(resumed.leaseId());
                assertThat(lease.accountId()).isEqualTo(maya.accountId());
                assertThat(lease.cursor()).isNull();
            });
        });
    }

    @Test
    void scopesLeasesToBoardAccountAndLoginAndKeepsOtherTabsOnLeave() {
        withRedis((instanceA, instanceB, redis) -> {
            UUID board = UUID.randomUUID();
            UUID otherBoard = UUID.randomUUID();
            var maya = identity();
            var otherLogin = new RedisPresenceLeases.Identity(maya.accountId(), UUID.randomUUID());
            var first = join(instanceA, board, maya);
            var second = join(instanceB, board, otherLogin);
            join(instanceA, board, maya);
            var contenderA = CompletableFuture.supplyAsync(() -> instanceA.join(board, maya).status());
            var contenderB = CompletableFuture.supplyAsync(() -> instanceB.join(board, otherLogin).status());
            assertThat(new RedisPresenceLeases.Status[] { contenderA.join(), contenderB.join() })
                    .containsExactlyInAnyOrder(APPLIED, LIMIT_REACHED);
            for (int remaining = 0; remaining < 28; remaining++) {
                join(instanceA, board, identity());
            }
            assertThat(instanceB.join(board, identity()).status()).isEqualTo(LIMIT_REACHED);

            assertThat(instanceB.resume(otherBoard, maya, first.leaseId()).status()).isEqualTo(MISSING);
            assertThat(instanceB.resume(board, otherLogin, first.leaseId()).status()).isEqualTo(NOT_OWNER);
            assertThat(instanceB.updateCursor(board, identity(), first, 1, POSITION)).isEqualTo(NOT_OWNER);
            assertThat(instanceA.leave(board, maya, first)).isEqualTo(APPLIED);
            assertThat(instanceB.heartbeat(board, maya, first)).isEqualTo(MISSING);
            assertThat(instanceB.snapshot(board).leases()).extracting(RedisPresenceLeases.Lease::leaseId)
                    .contains(second.leaseId()).doesNotContain(first.leaseId());
            assertThat(instanceB.snapshot(otherBoard).leases()).isEmpty();
        });
    }

    @Test
    void expiresTheCursorIndependentlyAndPrunesAnAbandonedLease() {
        withRedis((instanceA, instanceB, redis) -> {
            UUID board = UUID.randomUUID();
            var maya = identity();
            var connection = join(instanceA, board, maya);
            assertThat(instanceA.updateCursor(board, maya, connection, 1, POSITION)).isEqualTo(APPLIED);
            assertThat(instanceB.snapshot(board).leases()).singleElement()
                    .extracting(RedisPresenceLeases.Lease::cursor).isEqualTo(POSITION);

            await().atMost(Duration.ofSeconds(8)).untilAsserted(() -> {
                assertThat(instanceB.heartbeat(board, maya, connection)).isEqualTo(APPLIED);
                assertThat(instanceA.snapshot(board).leases()).singleElement()
                        .extracting(RedisPresenceLeases.Lease::cursor).isNull();
            });

            // Move the Redis deadline into the past without making the test wait for the idle lease TTL.
            String key = NAMESPACE + ":{" + board + "}";
            assertThat(redis.getExpire(key + ":leases")).isPositive();
            assertThat(redis.getExpire(key + ":expiry")).isPositive();
            redis.opsForZSet().add(key + ":expiry", connection.leaseId().toString(), 0);
            assertThat(instanceA.resume(board, maya, connection.leaseId()).status()).isEqualTo(MISSING);
            assertThat(instanceB.snapshot(board).leases()).isEmpty();
            assertThat(redis.hasKey(key + ":leases")).isFalse();
            assertThat(redis.hasKey(key + ":expiry")).isFalse();

            var replacement = join(instanceA, board, maya);
            redis.delete(key + ":expiry");
            assertThat(instanceB.snapshot(board).leases()).isEmpty();
            assertThat(instanceA.heartbeat(board, maya, replacement)).isEqualTo(MISSING);
        });
    }

    @Test
    void sharesTheAdaptiveRateAcrossClientsAndKeepsItAtFiveLeases() {
        withRedis((instanceA, instanceB, redis) -> {
            UUID board = UUID.randomUUID();
            for (int index = 0; index < 4; index++) {
                join(instanceA, board, identity());
            }
            var fifth = identity();
            var sixth = identity();
            var fifthLease = join(instanceA, board, fifth);
            assertThat(instanceB.snapshot(board).cursorHz()).isEqualTo(20);
            var sixthLease = join(instanceB, board, sixth);
            assertThat(instanceA.snapshot(board).cursorHz()).isEqualTo(10);

            assertThat(instanceA.leave(board, sixth, sixthLease)).isEqualTo(APPLIED);
            assertThat(instanceB.snapshot(board).cursorHz()).isEqualTo(10);
            assertThat(instanceB.leave(board, fifth, fifthLease)).isEqualTo(APPLIED);
            assertThat(instanceA.snapshot(board).cursorHz()).isEqualTo(20);
        });
    }

    private static RedisPresenceLeases.Connection join(RedisPresenceLeases store, UUID board,
            RedisPresenceLeases.Identity identity) {
        var joined = store.join(board, identity);
        assertThat(joined.status()).isEqualTo(APPLIED);
        return joined.connection();
    }

    private static RedisPresenceLeases.Identity identity() {
        return new RedisPresenceLeases.Identity(UUID.randomUUID(), UUID.randomUUID());
    }

    private static void withRedis(RedisScenario scenario) {
        try (GenericContainer<?> redis = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
                .withExposedPorts(6379)) {
            redis.start();
            var connectionA = new LettuceConnectionFactory(redis.getHost(), redis.getMappedPort(6379));
            var connectionB = new LettuceConnectionFactory(redis.getHost(), redis.getMappedPort(6379));
            connectionA.afterPropertiesSet();
            connectionB.afterPropertiesSet();
            try {
                var clientA = new StringRedisTemplate(connectionA);
                var clientB = new StringRedisTemplate(connectionB);
                var mapper = JsonMapper.builder().build();
                scenario.run(new RedisPresenceLeases(clientA, mapper, NAMESPACE),
                        new RedisPresenceLeases(clientB, mapper, NAMESPACE), clientA);
            } finally {
                connectionB.destroy();
                connectionA.destroy();
            }
        }
    }

    @FunctionalInterface
    private interface RedisScenario {
        void run(RedisPresenceLeases instanceA, RedisPresenceLeases instanceB, StringRedisTemplate redis);
    }
}
