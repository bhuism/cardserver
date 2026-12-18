package nl.appsource.cardserver.openapi.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import nl.appsource.cardserver.openapi.MyServerSentEvent;
import nl.appsource.cardserver.openapi.config.RedisTopics;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.Collections;

@Slf4j
@RequiredArgsConstructor
public class RedisSenderImpl implements RedisSender, KafkaSender {

    private final ReactiveStringRedisTemplate reactiveStringRedisTemplate;

    private final JsonMapper jsonMapper;

    @Override
    public void send(final String topic, final String message) {
        if (RedisTopics.SSE_TOPIC.equals(topic)) {
            reactiveStringRedisTemplate.convertAndSend(topic, message)
                .subscribe(
                    null,
                    error -> log.error("Failed to publish message to Redis channel: {}", topic, error)
                );
        } else {
            reactiveStringRedisTemplate.opsForStream()
                .add(topic, Collections.singletonMap("payload", message))
                .subscribe(
                    null,
                    error -> log.error("Failed to send message to Redis stream: {}", topic, error)
                );
        }
    }

    @Override
    public void sendSse(final MyServerSentEvent<?> message) {
        send(RedisTopics.SSE_TOPIC, jsonMapper.writeValueAsString(message));
    }

}
