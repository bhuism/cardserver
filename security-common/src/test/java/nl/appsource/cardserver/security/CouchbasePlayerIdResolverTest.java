package nl.appsource.cardserver.security;

import nl.appsource.cardserver.documents.entity.User;
import nl.appsource.cardserver.documents.repository.UserRepository;
import nl.appsource.cardserver.events.RedisStreams;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ReactiveHashOperations;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CouchbasePlayerIdResolverTest {

    private ReactiveHashOperations<String, Object, Object> hashOps;
    private UserRepository userRepository;
    private CouchbasePlayerIdResolver resolver;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        final ReactiveStringRedisTemplate redisTemplate = mock(ReactiveStringRedisTemplate.class);
        hashOps = mock(ReactiveHashOperations.class);
        when(redisTemplate.opsForHash()).thenReturn(hashOps);
        userRepository = mock(UserRepository.class);
        resolver = new CouchbasePlayerIdResolver(redisTemplate, userRepository, new JwtClaimExtractor("sub"));
    }

    @Test
    void returnsCachedUserIdOnRedisHitWithoutQueryingCouchbase() {
        final Jwt jwt = Jwt.withTokenValue("tok").header("alg", "RS256").subject("kc-sub").build();
        when(hashOps.get(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub")).thenReturn(Mono.just("cb-user-1"));

        StepVerifier.create(resolver.resolvePlayerId(jwt))
            .expectNext("cb-user-1")
            .verifyComplete();

        verify(userRepository, never()).findAllBySubject(any());
    }

    @Test
    void queriesCouchbaseAndCachesOnRedisMiss() {
        final Jwt jwt = Jwt.withTokenValue("tok")
            .header("alg", "RS256")
            .subject("kc-sub")
            .claim("email", "alice@example.com")
            .build();
        final User user = new User();
        user.setId("cb-user-2");
        user.setSubject("kc-sub");

        when(hashOps.get(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub")).thenReturn(Mono.empty());
        when(userRepository.findAllBySubject("kc-sub")).thenReturn(Flux.just(user));
        when(hashOps.put(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub", "cb-user-2")).thenReturn(Mono.just(true));

        StepVerifier.create(resolver.resolvePlayerId(jwt))
            .expectNext("cb-user-2")
            .verifyComplete();

        verify(hashOps).put(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub", "cb-user-2");
    }

    @Test
    void fallsBackToSubjectWhenUserDoesNotExistYet() {
        final Jwt jwt = Jwt.withTokenValue("tok")
            .header("alg", "RS256")
            .subject("new-sub-3")
            .claim("email", "new@example.com")
            .build();

        when(hashOps.get(RedisStreams.USER_SUBJECT_TO_ID_KEY, "new-sub-3")).thenReturn(Mono.empty());
        when(userRepository.findAllBySubject("new-sub-3")).thenReturn(Flux.empty());
        when(userRepository.findAllByEmailIgnoreCase("new@example.com")).thenReturn(Flux.empty());
        when(userRepository.findById("new-sub-3")).thenReturn(Mono.empty());

        StepVerifier.create(resolver.resolvePlayerId(jwt))
            .expectNext("new-sub-3")
            .verifyComplete();

        verify(hashOps, never()).put(any(), any(), any());
        verify(hashOps, never()).putIfAbsent(any(), any(), any());
    }
}
