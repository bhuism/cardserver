package nl.appsource.cardserver.query;

import nl.appsource.cardserver.contracts.model.AiRisc;
import nl.appsource.cardserver.contracts.model.Card;
import nl.appsource.cardserver.contracts.model.GameVariant;
import nl.appsource.cardserver.contracts.model.Suit;
import nl.appsource.cardserver.documents.entity.Game;
import nl.appsource.cardserver.documents.entity.User;
import nl.appsource.cardserver.documents.repository.BoomRepository;
import nl.appsource.cardserver.documents.repository.GameRepository;
import nl.appsource.cardserver.documents.repository.UserRepository;
import nl.appsource.cardserver.events.RedisStreams;
import nl.appsource.cardserver.query.controller.GameQueryController;
import nl.appsource.cardserver.query.controller.ResyncController;
import nl.appsource.cardserver.query.controller.UserQueryController;
import nl.appsource.cardserver.query.service.UserQueryService;
import nl.appsource.cardserver.security.StatelessResourceServerSecurityConfig;
import nl.appsource.cardserver.webflux.WebFluxCommonConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webflux.test.autoconfigure.WebFluxTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.Limit;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamRecords;
import org.springframework.data.redis.core.ReactiveStreamOperations;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.springSecurity;

@WebFluxTest(controllers = {GameQueryController.class, UserQueryController.class, ResyncController.class})
@Import({
    StatelessResourceServerSecurityConfig.class,
    WebFluxCommonConfig.class,
    UserQueryService.class
})
@ActiveProfiles("citest")
class QueryControllersTest {

    @Autowired
    private ApplicationContext applicationContext;

    private WebTestClient webTestClient;

    @BeforeEach
    void setUp() {
        this.webTestClient = WebTestClient.bindToApplicationContext(applicationContext)
            .apply(springSecurity())
            .configureClient()
            .build();
    }

    @MockitoBean
    private GameRepository gameRepository;

    @MockitoBean
    private BoomRepository boomRepository;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private ReactiveJwtDecoder reactiveJwtDecoder;

    @MockitoBean
    private ReactiveStringRedisTemplate redisTemplate;

    @Test
    void getGameStripsOpponentUnplayedCardsAndBlocksNonParticipants() {
        final Game game = new Game();
        game.setId("game-1");
        game.setVersion(101L);
        game.setCreator("p0");
        game.setDealer(0);
        game.setTrump(Suit.Hearts);
        game.setGameVariant(GameVariant.ROTTERDAMS);
        game.setAiRisc(AiRisc.MEDIUM);
        game.setPlayers(new ArrayList<>(List.of("p0", "p1", "p2", "p3")));
        game.setTurns(new ArrayList<>(List.of(Card.Kh)));
        game.setPlayerCard(new HashMap<>(Map.of(
            Card.Ah, 0,
            Card.Kh, 1,
            Card.Qh, 1,
            Card.Jh, 2
        )));

        when(gameRepository.findById("game-1")).thenReturn(Mono.just(game));

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("p0")))
            .get()
            .uri("/api/v1/games/game-1")
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.version").isEqualTo(101)
            .jsonPath("$.playerCard.Ah").isEqualTo(0)
            .jsonPath("$.playerCard.Kh").isEqualTo(1)
            .jsonPath("$.playerCard.Qh").doesNotExist()
            .jsonPath("$.playerCard.Jh").doesNotExist();

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("intruder")))
            .get()
            .uri("/api/v1/games/game-1")
            .exchange()
            .expectStatus().isForbidden()
            .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void completedGameRevealsAll32Cards() {
        final Game game = new Game();
        game.setId("game-done");
        game.setVersion(202L);
        game.setCreator("p0");
        game.setDealer(0);
        game.setTrump(Suit.Spades);
        game.setGameVariant(GameVariant.AMSTERDAMS);
        game.setPlayers(new ArrayList<>(List.of("p0", "p1", "p2", "p3")));
        final List<Card> allCards = Arrays.asList(Card.values());
        game.setTurns(new ArrayList<>(allCards));
        final Map<Card, Integer> playerCard = new HashMap<>();
        for (int i = 0; i < allCards.size(); i++) {
            playerCard.put(allCards.get(i), i % 4);
        }
        game.setPlayerCard(playerCard);

        when(gameRepository.findById("game-done")).thenReturn(Mono.just(game));

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("p0")))
            .get()
            .uri("/api/v1/games/game-done")
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.completed").isEqualTo(true)
            .jsonPath("$.playerCard.length()").isEqualTo(32);
    }

    @Test
    void getOtherUserReturnsPublicProfileWithoutPii() {
        final User bob = new User();
        bob.setId("bob-1");
        bob.setVersion(12L);
        bob.setDisplayName("Bob");
        bob.setName("Bob Secret");
        bob.setEmail("bob@secret.com");
        bob.setSubject("sub-bob");
        bob.setProviderId("keycloak");
        bob.setInvites(new ArrayList<>(List.of("alice-1")));

        when(userRepository.findById("bob-1")).thenReturn(Mono.just(bob));

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("alice-1")))
            .get()
            .uri("/api/v1/users/bob-1")
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.id").isEqualTo("bob-1")
            .jsonPath("$.version").isEqualTo(12)
            .jsonPath("$.displayName").isEqualTo("Bob")
            .jsonPath("$.email").doesNotExist()
            .jsonPath("$.subject").doesNotExist()
            .jsonPath("$.providerId").doesNotExist()
            .jsonPath("$.invites").doesNotExist();
    }

    @Test
    void getSelfByUserIdReturnsFullProfileAndForbidsOtherUsersPrivateEndpoints() {
        final User alice = new User();
        alice.setId("alice-1");
        alice.setVersion(5L);
        alice.setDisplayName("Alice");
        alice.setName("Alice A");
        alice.setEmail("alice@example.com");
        alice.setSubject("alice-1");
        alice.setProviderId("keycloak");
        alice.setInvites(new ArrayList<>(List.of("bob-1")));

        when(userRepository.findById("alice-1")).thenReturn(Mono.just(alice));
        when(userRepository.getFriends("alice-1")).thenReturn(Flux.empty());
        when(userRepository.findIncomingInvites("alice-1")).thenReturn(Flux.empty());

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("alice-1")))
            .get()
            .uri("/api/v1/users/alice-1")
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.id").isEqualTo("alice-1")
            .jsonPath("$.email").isEqualTo("alice@example.com")
            .jsonPath("$.invites[0]").isEqualTo("bob-1");

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("alice-1")))
            .get()
            .uri("/api/v1/users/alice-1/friends")
            .exchange()
            .expectStatus().isOk();

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("alice-1")))
            .get()
            .uri("/api/v1/users/bob-1/friends")
            .exchange()
            .expectStatus().isForbidden()
            .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON);

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("alice-1")))
            .get()
            .uri("/api/v1/users/bob-1/invites")
            .exchange()
            .expectStatus().isForbidden()
            .expectHeader().contentType(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    @SuppressWarnings("unchecked")
    void resyncSnapshotReturnsSanitizedState() {
        final User alice = new User();
        alice.setId("alice-1");
        alice.setVersion(5L);
        alice.setDisplayName("Alice");
        alice.setName("Alice A");
        alice.setEmail("alice@example.com");
        alice.setProviderId("keycloak");
        alice.setInvites(new ArrayList<>());

        final ReactiveStreamOperations<String, Object, Object> streamOps = mock(ReactiveStreamOperations.class);
        final MapRecord<String, Object, Object> latestRecord = StreamRecords.newRecord()
            .in(RedisStreams.DOMAIN_EVENTS)
            .withId(RecordId.of("1700000000000-0"))
            .ofMap(Map.of("eventId", "1700000000000-0"));
        when(redisTemplate.opsForStream()).thenReturn(streamOps);
        when(streamOps.reverseRange(eq(RedisStreams.DOMAIN_EVENTS), any(Range.class), any(Limit.class)))
            .thenReturn(Flux.just(latestRecord));

        when(userRepository.findById("alice-1")).thenReturn(Mono.just(alice));
        when(userRepository.getFriends("alice-1")).thenReturn(Flux.empty());
        when(userRepository.findIncomingInvites("alice-1")).thenReturn(Flux.empty());
        when(gameRepository.findGamesByUserId("alice-1", 50)).thenReturn(Flux.empty());
        when(boomRepository.findBoomsByUserId("alice-1", 50)).thenReturn(Flux.empty());

        webTestClient.mutateWith(mockJwt().jwt(jwt -> jwt.subject("alice-1")))
            .get()
            .uri("/api/v1/resync")
            .exchange()
            .expectStatus().isOk()
            .expectBody()
            .jsonPath("$.self.id").isEqualTo("alice-1")
            .jsonPath("$.self.version").isEqualTo(5)
            .jsonPath("$.games").isArray()
            .jsonPath("$.booms").isArray()
            .jsonPath("$.latestEventId").isEqualTo("1700000000000-0");
    }

    @Test
    void getQueryOpenApiSpecReturnsYamlWithoutAuthentication() {
        webTestClient.get()
            .uri("/schema/query-api.yaml")
            .exchange()
            .expectStatus().isOk()
            .expectHeader().contentType(MediaType.parseMediaType("application/yaml"))
            .expectBody(String.class)
            .value(body -> {
                assertThat(body).contains("operationId: getGames");
                assertThat(body).doesNotContain("operationId: createGame");
            });
    }
}
