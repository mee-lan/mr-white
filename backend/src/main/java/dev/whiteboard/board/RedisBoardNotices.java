package dev.whiteboard.board;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

final class RedisBoardNotices implements MessageListener {

    private static final Logger LOG = LoggerFactory.getLogger(RedisBoardNotices.class);

    private final StringRedisTemplate redis;
    private final JsonMapper json;
    private final BoardUpdates updates;
    private final ChannelTopic topic;

    RedisBoardNotices(StringRedisTemplate redis, JsonMapper json, BoardUpdates updates, ChannelTopic topic) {
        this.redis = redis;
        this.json = json;
        this.updates = updates;
        this.topic = topic;
    }

    void publish(BoardEvent event) {
        try {
            redis.convertAndSend(topic.getTopic(), json.writeValueAsString(event));
        } catch (DataAccessException | JacksonException exception) {
            LOG.warn("Could not publish committed board notice for board {} at sequence {}; catch-up remains available",
                    event.boardId(), event.sequence(), exception);
        }
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        updates.publishCommittedEvent(json.readValue(message.getBody(), BoardEvent.class));
    }
}
