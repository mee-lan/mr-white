package dev.whiteboard.board;

import dev.whiteboard.operations.OperationalMetrics;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@Profile("redis")
class RedisBoardNoticeConfiguration {

    private final ChannelTopic topic;

    RedisBoardNoticeConfiguration(@Value("${whiteboard.notices.redis-channel:whiteboard:local:board-notices}")
            String channel) {
        topic = new ChannelTopic(channel);
    }

    @Bean
    RedisBoardNotices redisBoardNotices(StringRedisTemplate redis, JsonMapper json, BoardUpdates updates, OperationalMetrics metrics) {
        return new RedisBoardNotices(redis, json, updates, topic, metrics);
    }

    @Bean
    RedisMessageListenerContainer boardNoticeListener(RedisConnectionFactory redis, RedisBoardNotices notices) {
        RedisMessageListenerContainer listener = new RedisMessageListenerContainer();
        listener.setConnectionFactory(redis);
        listener.addMessageListener(notices, topic);
        return listener;
    }
}
