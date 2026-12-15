package dev.whiteboard.presence;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
@Profile("redis")
final class RedisPresenceLeases {

    private static final RedisScript<String> TRANSITION =
            RedisScript.of(new ClassPathResource("redis/presence-leases.lua"), String.class);

    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final String namespace;

    RedisPresenceLeases(StringRedisTemplate redis, JsonMapper json,
            @Value("${whiteboard.presence.redis-namespace:whiteboard:local:presence}") String namespace) {
        this.redis = redis;
        this.json = json;
        this.namespace = namespace;
    }

    Acquisition join(UUID board, Identity owner) {
        return acquire("join", board, owner, UUID.randomUUID());
    }

    Acquisition resume(UUID board, Identity owner, UUID leaseId) {
        return acquire("resume", board, owner, leaseId);
    }

    Status heartbeat(UUID board, Identity owner, Connection connection) {
        return change("heartbeat", board, owner, connection);
    }

    Status leave(UUID board, Identity owner, Connection connection) {
        return change("leave", board, owner, connection);
    }

    Status updateCursor(UUID board, Identity owner, Connection connection, long counter, Cursor cursor) {
        if (counter < 1) {
            throw new IllegalArgumentException("Cursor counter must be positive");
        }
        return Status.valueOf(execute(board, "cursor", connection.leaseId().toString(),
                owner.accountId().toString(), owner.loginSessionId().toString(),
                Long.toString(connection.generation()), Long.toString(counter),
                cursor == null ? "" : json.writeValueAsString(cursor)));
    }

    Snapshot snapshot(UUID board) {
        return json.readValue(execute(board, "snapshot"), Snapshot.class);
    }

    private Acquisition acquire(String operation, UUID board, Identity owner, UUID leaseId) {
        String result = execute(board, operation, leaseId.toString(), owner.accountId().toString(),
                owner.loginSessionId().toString());
        var reply = json.readValue(result, AcquisitionReply.class);
        Connection connection = reply.status() == Status.APPLIED ? new Connection(leaseId, reply.generation()) : null;
        return new Acquisition(reply.status(), connection);
    }

    private Status change(String operation, UUID board, Identity owner, Connection connection) {
        return Status.valueOf(execute(board, operation, connection.leaseId().toString(),
                owner.accountId().toString(), owner.loginSessionId().toString(),
                Long.toString(connection.generation())));
    }

    private String execute(UUID board, Object... args) {
        // The hash tag places both keys in the same Redis Cluster slot.
        String key = namespace + ":{" + Objects.requireNonNull(board) + "}";
        return Objects.requireNonNull(redis.execute(TRANSITION, List.of(key + ":leases", key + ":expiry"), args));
    }

    enum Status {
        APPLIED, LIMIT_REACHED, MISSING, NOT_OWNER, STALE_CONNECTION, STALE_CURSOR, RATE_LIMITED
    }

    record Identity(UUID accountId, UUID loginSessionId) {
    }

    record Connection(UUID leaseId, long generation) {
    }

    record Acquisition(Status status, Connection connection) {
    }

    record Snapshot(int cursorHz, long cursorExpiryInMillis, List<Lease> leases) {
    }

    record Lease(UUID leaseId, UUID accountId, long generation, Cursor cursor) {
    }

    record Cursor(double x, double y) {
        Cursor {
            if (!Double.isFinite(x) || !Double.isFinite(y)) {
                throw new IllegalArgumentException("Cursor coordinates must be finite");
            }
        }
    }

    private record AcquisitionReply(Status status, long generation) {
    }
}
