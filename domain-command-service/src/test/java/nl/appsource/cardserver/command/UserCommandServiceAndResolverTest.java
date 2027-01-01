package nl.appsource.cardserver.command;

import nl.appsource.cardserver.command.service.CommandStreamPublisher;
import nl.appsource.cardserver.command.service.UserCommandService;
import nl.appsource.cardserver.contracts.model.UserMessageDto;
import nl.appsource.cardserver.documents.entity.User;
import nl.appsource.cardserver.documents.repository.UserRepository;
import nl.appsource.cardserver.events.RedisStreams;
import nl.appsource.cardserver.security.CouchbasePlayerIdResolver;
import nl.appsource.cardserver.security.JwtClaimExtractor;
import nl.appsource.cardserver.webflux.BadRequestException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.ReactiveHashOperations;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserCommandServiceAndResolverTest {

    private ReactiveStringRedisTemplate redisTemplate;
    private ReactiveHashOperations<String, Object, Object> hashOps;
    private UserRepository userRepository;
    private CommandStreamPublisher streamPublisher;
    private CouchbasePlayerIdResolver resolver;
    private UserCommandService userCommandService;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redisTemplate = mock(ReactiveStringRedisTemplate.class);
        hashOps = mock(ReactiveHashOperations.class);
        when(redisTemplate.opsForHash()).thenReturn(hashOps);
        userRepository = mock(UserRepository.class);
        streamPublisher = mock(CommandStreamPublisher.class);
        final JwtClaimExtractor claimExtractor = new JwtClaimExtractor("sub");
        resolver = new CouchbasePlayerIdResolver(redisTemplate, userRepository, claimExtractor);
        userCommandService = new UserCommandService(userRepository, claimExtractor, streamPublisher, resolver);
    }

    @Test
    void resolverReturnsCachedUserIdOnRedisHitWithoutQueryingCouchbase() {
        final Jwt jwt = Jwt.withTokenValue("tok")
            .header("alg", "RS256")
            .subject("kc-sub-1")
            .build();
        when(hashOps.get(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub-1")).thenReturn(Mono.just("legacy-doc-id"));

        StepVerifier.create(resolver.resolvePlayerId(jwt))
            .expectNext("legacy-doc-id")
            .verifyComplete();

        verify(userRepository, never()).findAllBySubject(any());
    }

    @Test
    void resolverFallsBackToCouchbaseBySubjectAndPopulatesRedisOnMiss() {
        final Jwt jwt = Jwt.withTokenValue("tok")
            .header("alg", "RS256")
            .subject("kc-sub-2")
            .claim("email", "alice@example.com")
            .build();
        final User user = new User();
        user.setId("legacy-doc-2");
        user.setSubject("kc-sub-2");

        when(hashOps.get(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub-2")).thenReturn(Mono.empty());
        when(userRepository.findAllBySubject("kc-sub-2")).thenReturn(Flux.just(user));
        when(hashOps.put(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub-2", "legacy-doc-2")).thenReturn(Mono.just(true));

        StepVerifier.create(resolver.resolvePlayerId(jwt))
            .expectNext("legacy-doc-2")
            .verifyComplete();

        verify(hashOps).put(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub-2", "legacy-doc-2");
    }

    @Test
    void resolverFallsBackToSubjectWhenUserDoesNotExistYet() {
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

    @Test
    void loadUserLinksLegacyUserByEmailBackfillsSubjectAndCachesMapping() {
        final Jwt jwt = Jwt.withTokenValue("tok")
            .header("alg", "RS256")
            .subject("kc-sub-legacy")
            .claim("email", "legacy@example.com")
            .claim("name", "Legacy Player")
            .build();

        final User legacyUser = new User();
        legacyUser.setId("legacy-doc-id-99");
        legacyUser.setEmail("legacy@example.com");
        legacyUser.setDisplayName("Legacy");

        when(userRepository.findAllBySubject("kc-sub-legacy")).thenReturn(Flux.empty());
        when(userRepository.findAllByEmailIgnoreCase("legacy@example.com")).thenReturn(Flux.just(legacyUser));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> Mono.just(inv.getArgument(0)));
        when(hashOps.put(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub-legacy", "legacy-doc-id-99"))
            .thenReturn(Mono.just(true));

        StepVerifier.create(userCommandService.loadUser(jwt))
            .assertNext(dto -> {
                assertEquals("legacy-doc-id-99", dto.id());
                assertEquals("kc-sub-legacy", dto.subject());
            })
            .verifyComplete();

        final ArgumentCaptor<User> savedCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(savedCaptor.capture());
        assertEquals("legacy-doc-id-99", savedCaptor.getValue().getId());
        assertEquals("kc-sub-legacy", savedCaptor.getValue().getSubject());
        verify(hashOps).put(RedisStreams.USER_SUBJECT_TO_ID_KEY, "kc-sub-legacy", "legacy-doc-id-99");
    }

    @Test
    void loadUserCreatesNewUserWithSubjectAsIdAndCachesMapping() {
        final Jwt jwt = Jwt.withTokenValue("tok")
            .header("alg", "RS256")
            .subject("brand-new-sub")
            .claim("email", "brandnew@example.com")
            .claim("name", "Brand New")
            .build();

        when(userRepository.findAllBySubject("brand-new-sub")).thenReturn(Flux.empty());
        when(userRepository.findAllByEmailIgnoreCase("brandnew@example.com")).thenReturn(Flux.empty());
        when(userRepository.findById("brand-new-sub")).thenReturn(Mono.empty());
        when(userRepository.save(any(User.class))).thenAnswer(inv -> Mono.just(inv.getArgument(0)));
        when(hashOps.putIfAbsent(RedisStreams.USER_SUBJECT_TO_ID_KEY, "brand-new-sub", "brand-new-sub"))
            .thenReturn(Mono.just(true));

        StepVerifier.create(userCommandService.loadUser(jwt))
            .assertNext(dto -> {
                assertEquals("brand-new-sub", dto.id());
                assertEquals("brand-new-sub", dto.subject());
                assertEquals("Brand New", dto.displayName());
            })
            .verifyComplete();

        verify(hashOps).putIfAbsent(RedisStreams.USER_SUBJECT_TO_ID_KEY, "brand-new-sub", "brand-new-sub");
    }

    @Test
    void loadUserUpdatesStaleSubjectWhenMatchedByEmailAndPreservesDocumentId() {
        final Jwt jwt = Jwt.withTokenValue("tok")
            .header("alg", "RS256")
            .subject("new-kc-sub")
            .claim("email", "migrated@example.com")
            .claim("name", "Migrated Player")
            .build();

        final User legacyUser = new User();
        legacyUser.setId("legacy-doc-id-42");
        legacyUser.setSubject("old-idp-sub");
        legacyUser.setEmail("migrated@example.com");
        legacyUser.setDisplayName("Migrated");

        when(userRepository.findAllBySubject("new-kc-sub")).thenReturn(Flux.empty());
        when(userRepository.findAllByEmailIgnoreCase("migrated@example.com")).thenReturn(Flux.just(legacyUser));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> Mono.just(inv.getArgument(0)));
        when(hashOps.put(RedisStreams.USER_SUBJECT_TO_ID_KEY, "new-kc-sub", "legacy-doc-id-42"))
            .thenReturn(Mono.just(true));

        StepVerifier.create(userCommandService.loadUser(jwt))
            .assertNext(dto -> {
                assertEquals("legacy-doc-id-42", dto.id());
                assertEquals("new-kc-sub", dto.subject());
            })
            .verifyComplete();

        final ArgumentCaptor<User> savedCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(savedCaptor.capture());
        assertEquals("legacy-doc-id-42", savedCaptor.getValue().getId());
        assertEquals("new-kc-sub", savedCaptor.getValue().getSubject());
        verify(hashOps).put(RedisStreams.USER_SUBJECT_TO_ID_KEY, "new-kc-sub", "legacy-doc-id-42");
    }

    @Test
    void sendMessagePublishesWithAuthenticatedSenderId() {
        when(streamPublisher.publishUserMessage(any(UserMessageDto.class))).thenReturn(Mono.just(RecordId.of("1-0")));

        final UserMessageDto msg = new UserMessageDto("spoofed", Set.of("bob-1", "carol-1"), "Hello!");

        StepVerifier.create(userCommandService.sendMessage("alice-1", msg))
            .verifyComplete();

        verify(userRepository, never()).getFriendIds(any());
        final ArgumentCaptor<UserMessageDto> captor = ArgumentCaptor.forClass(UserMessageDto.class);
        verify(streamPublisher).publishUserMessage(captor.capture());
        assertEquals("alice-1", captor.getValue().senderId());
        assertEquals(Set.of("bob-1", "carol-1"), captor.getValue().recipients());
        assertEquals("Hello!", captor.getValue().message());
    }

    @Test
    void sendMessageRejectsEmptyRecipientsWithBadRequest() {
        final UserMessageDto msg = new UserMessageDto("alice-1", Set.of(), "Hi!");

        StepVerifier.create(userCommandService.sendMessage("alice-1", msg))
            .expectError(BadRequestException.class)
            .verify();

        verify(streamPublisher, never()).publishUserMessage(any());
    }
}
