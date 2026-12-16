package dev.whiteboard.board;

import dev.whiteboard.operations.OperationalMetrics;

import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

final class RedisBoardNotices implements MessageListener {

    private final StringRedisTemplate redis;
    private final OperationalMetrics metrics;
    private final JsonMapper json;
    private final BoardUpdates updates;
    private final ChannelTopic topic;

    RedisBoardNotices(StringRedisTemplate redis, JsonMapper json, BoardUpdates updates, ChannelTopic topic, OperationalMetrics metrics) {
        this.metrics = metrics;
        this.redis = redis;
        this.json = json;
        this.updates = updates;
        this.topic = topic;
    }

    void publish(BoardEvent event) {
        long started = System.nanoTime();
        boolean success = false;
        try {
            redis.convertAndSend(topic.getTopic(), json.writeValueAsString(event));
            success = true;
        } catch (DataAccessException | JacksonException exception) {
            metrics.failure(OperationalMetrics.Operation.DURABLE_NOTICE);
        } finally {
            metrics.finished(OperationalMetrics.Operation.DURABLE_NOTICE, started, success);
        }
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        updates.publishCommittedEvent(json.readValue(message.getBody(), BoardEvent.class));
    }
}
