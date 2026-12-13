package dev.whiteboard.presence;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;

final class RedisPresenceNotices {

    private static final Logger LOG = LoggerFactory.getLogger(RedisPresenceNotices.class);

    private final StringRedisTemplate redis;
    private final ChannelTopic topic;
    private final AtomicBoolean failed = new AtomicBoolean();

    RedisPresenceNotices(StringRedisTemplate redis, ChannelTopic topic) {
        this.redis = redis;
        this.topic = topic;
    }

    void publish(UUID boardId) {
        try {
            redis.convertAndSend(topic.getTopic(), boardId.toString());
            failed.set(false);
        } catch (DataAccessException exception) {
            if (failed.compareAndSet(false, true)) {
                LOG.warn("Could not publish presence invalidation. Periodic snapshots can still reconcile.", exception);
            }
        }
    }
}
