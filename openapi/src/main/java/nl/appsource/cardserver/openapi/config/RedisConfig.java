package nl.appsource.cardserver.openapi.config;

import nl.appsource.cardserver.openapi.service.RedisSender;
import nl.appsource.cardserver.openapi.service.RedisSenderImpl;
import nl.appsource.cardserver.openapi.service.SseEventSender;
import nl.appsource.cardserver.openapi.service.SseEventSenderImpl;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.stream.StreamReceiver;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;

@Configuration
public class RedisConfig {

    @Bean
    @ConditionalOnMissingBean
    public ReactiveStringRedisTemplate reactiveStringRedisTemplate(final ReactiveRedisConnectionFactory connectionFactory) {
        return new ReactiveStringRedisTemplate(connectionFactory);
    }

    @Bean
    @ConditionalOnMissingBean
    public StreamReceiver<String, MapRecord<String, String, String>> streamReceiver(final ReactiveRedisConnectionFactory connectionFactory) {
        return StreamReceiver.create(connectionFactory, StreamReceiver.StreamReceiverOptions.builder()
            .pollTimeout(Duration.ofSeconds(1))
            .build());
    }

    @Bean
    @ConditionalOnMissingBean
    public RedisSender redisSender(final ReactiveStringRedisTemplate reactiveStringRedisTemplate, final JsonMapper jsonMapper) {
        return new RedisSenderImpl(reactiveStringRedisTemplate, jsonMapper);
    }

    @Bean
    @ConditionalOnMissingBean
    public SseEventSender sseEventSender(final RedisSender redisSender) {
        return new SseEventSenderImpl(redisSender);
    }

}
