package dev.whiteboard.presence;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import dev.whiteboard.operations.OperationalMetrics;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;

final class RedisPresenceNotices {

    private final StringRedisTemplate redis;
    private final OperationalMetrics metrics;
    private final ChannelTopic topic;
    private final AtomicBoolean failed = new AtomicBoolean();

    RedisPresenceNotices(StringRedisTemplate redis, ChannelTopic topic, OperationalMetrics metrics) {
        this.metrics = metrics;
        this.redis = redis;
        this.topic = topic;
    }

    void publish(UUID boardId) {
        long started = System.nanoTime();
        boolean success = false;
        try {
            redis.convertAndSend(topic.getTopic(), boardId.toString());
            failed.set(false);
            success = true;
        } catch (DataAccessException exception) {
            if (failed.compareAndSet(false, true)) {
                metrics.failure(OperationalMetrics.Operation.PRESENCE_NOTICE);
            }
        } finally {
            metrics.finished(OperationalMetrics.Operation.PRESENCE_NOTICE, started, success);
        }
    }
}
