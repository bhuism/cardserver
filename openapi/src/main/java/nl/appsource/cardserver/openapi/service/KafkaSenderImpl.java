package nl.appsource.cardserver.openapi.service;

import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import tools.jackson.databind.json.JsonMapper;

@Deprecated
public class KafkaSenderImpl extends RedisSenderImpl {

    public KafkaSenderImpl(final ReactiveStringRedisTemplate reactiveStringRedisTemplate, final JsonMapper jsonMapper) {
        super(reactiveStringRedisTemplate, jsonMapper);
    }

}
