package nl.appsource.cardserver.query;

import nl.appsource.cardserver.documents.entity.User;
import nl.appsource.cardserver.documents.repository.UserRepository;
import nl.appsource.cardserver.events.RedisStreams;
import nl.appsource.cardserver.query.security.CouchbasePlayerIdResolver;
import nl.appsource.cardserver.security.JwtClaimExtractor;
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
    void returnsCachedUserIdOnRedisHit() {
        final Jwt jwt = Jwt.withTokenValue("tok").header("alg", "RS256").subject("kc-sub").build();
        when(hashOps.get(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub")).thenReturn(Mono.just("cb-user-1"));

        StepVerifier.create(resolver.resolvePlayerId(jwt))
            .expectNext("cb-user-1")
            .verifyComplete();

        verify(userRepository, never()).findAllBySubject(any());
    }

    @Test
    void queriesCouchbaseAndCachesOnRedisMiss() {
        final Jwt jwt = Jwt.withTokenValue("tok").header("alg", "RS256").subject("kc-sub").build();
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
    void warmCachePopulatesSubjectToDocumentIdEntriesFromCouchbase() {
        final User legacyUser = new User();
        legacyUser.setId("legacy-doc-1");
        legacyUser.setSubject("kc-sub-1");

        final User duplicateSubUser = new User();
        duplicateSubUser.setId("kc-sub-1");
        duplicateSubUser.setSubject("kc-sub-1");

        final User directUser = new User();
        directUser.setId("kc-sub-2");
        directUser.setSubject("kc-sub-2");

        final User aiUser = new User();
        aiUser.setId("ai-user-1");

        when(userRepository.findAll()).thenReturn(Flux.just(legacyUser, duplicateSubUser, directUser, aiUser));
        when(hashOps.put(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub-1", "legacy-doc-1")).thenReturn(Mono.just(true));
        when(hashOps.putIfAbsent(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub-2", "kc-sub-2")).thenReturn(Mono.just(true));

        StepVerifier.create(resolver.warmCache())
            .expectNext(2L)
            .verifyComplete();

        verify(hashOps).put(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub-1", "legacy-doc-1");
        verify(hashOps).putIfAbsent(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub-2", "kc-sub-2");
        verify(hashOps, never()).putIfAbsent(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub-1", "kc-sub-1");
    }
}
