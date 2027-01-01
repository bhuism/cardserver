package nl.appsource.cardserver.command.config;

import nl.appsource.cardserver.documents.repository.UserRepository;
import nl.appsource.cardserver.events.EventEnvelopeCodec;
import nl.appsource.cardserver.events.GameEventCommandCodec;
import nl.appsource.cardserver.security.CouchbasePlayerIdResolver;
import nl.appsource.cardserver.security.JwtClaimExtractor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class CommandConfig {

    @Bean
    public EventEnvelopeCodec eventEnvelopeCodec(final JsonMapper jsonMapper) {
        return new EventEnvelopeCodec(jsonMapper);
    }

    @Bean
    public GameEventCommandCodec gameEventCommandCodec(final JsonMapper jsonMapper) {
        return new GameEventCommandCodec(jsonMapper);
    }

    @Bean
    @Primary
    public CouchbasePlayerIdResolver couchbasePlayerIdResolver(
        final ReactiveStringRedisTemplate redisTemplate,
        final UserRepository userRepository,
        final JwtClaimExtractor claimExtractor
    ) {
        return new CouchbasePlayerIdResolver(redisTemplate, userRepository, claimExtractor);
    }
}
