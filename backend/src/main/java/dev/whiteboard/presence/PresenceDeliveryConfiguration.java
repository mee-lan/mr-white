package dev.whiteboard.presence;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import dev.whiteboard.operations.OperationalMetrics;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@Profile("redis")
class PresenceDeliveryConfiguration {

    private final ChannelTopic topic;

    PresenceDeliveryConfiguration(@Value("${whiteboard.presence.redis-channel:whiteboard:local:presence-notices}")
            String channel) {
        topic = new ChannelTopic(channel);
    }

    @Bean
    RedisPresenceNotices presenceNotices(StringRedisTemplate redis, OperationalMetrics metrics) {
        return new RedisPresenceNotices(redis, topic, metrics);
    }

    @Bean
    RedisMessageListenerContainer presenceNoticeListener(RedisConnectionFactory redis, PresenceFanout fanout) {
        var listener = new RedisMessageListenerContainer();
        listener.setConnectionFactory(redis);
        listener.addMessageListener((message, pattern) -> {
            String boardId = new String(message.getBody(), StandardCharsets.UTF_8);
            try {
                fanout.invalidate(UUID.fromString(boardId));
            } catch (IllegalArgumentException ignored) {
                // The channel carries only board UUIDs.
            }
        }, topic);
        return listener;
    }

    @Bean(defaultCandidate = false)
    ThreadPoolTaskScheduler presenceClock() {
        var scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(2);
        scheduler.setThreadNamePrefix("presence-clock-");
        return scheduler;
    }

    @Bean(defaultCandidate = false)
    ThreadPoolTaskExecutor presenceSenders() {
        var senders = new ThreadPoolTaskExecutor();
        senders.setCorePoolSize(8);
        senders.setMaxPoolSize(8);
        senders.setQueueCapacity(128);
        senders.setThreadNamePrefix("presence-send-");
        return senders;
    }
}
