package nl.appsource.cardserver.query.config;

import nl.appsource.cardserver.documents.repository.UserRepository;
import nl.appsource.cardserver.security.CouchbasePlayerIdResolver;
import nl.appsource.cardserver.security.JwtClaimExtractor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;

@Configuration
public class QueryConfig {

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
