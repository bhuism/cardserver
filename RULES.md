---
sessionId: session-261218-112831-1oog
---

# Requirements

### Overview & Goals
Refactor the existing `cardserver` Klaverjas card game backend (Java 25, Spring Boot 4.0.2, Maven) into a stateless, reactive CQRS + SSE microservices architecture with strict Single Responsibility Principle (SRP) and Separation of Concerns (Soc).

Key goals:
- **Stateless OAuth2/OIDC security:** Replace the current DB-backed `MyJwtAuthenticationConverter` with local Keycloak JWKS JWT validation across all HTTP services (no Spring API Gateway, no Redis sessions).
- **CQRS split:** Separate write mutations (`domain-command-service`) from read/snapshot hydration (`domain-query-service`), both backed by reactive Couchbase with `@Version`/CAS optimistic locking.
- **CDC + Reactive Redis Streams:** Completely replace Apache Kafka with Reactive Redis Streams. Stream Couchbase mutations via DCP (`cdc-publisher-service`) into Redis Streams wrapped in a typed `EventEnvelope<T>`.
- **Zero-leak real-time SSE:** Deliver real-time updates via `sse-stream-service` supporting `Last-Event-ID` replay, evicted-ID `RESYNC`, 20s heartbeats, backpressure, pre-JWT-expiry stream closure, and strict per-player visibility sanitization (never leaking opponents' unplayed hands or user PII).
- **Preserve game & AI engines:** Retain `gameengine` (game state transitions & delayed execution) and `aiplayer` (automated AI bidding/card play), migrated to Reactive Redis Streams.

### Scope
#### In Scope
- Refactoring the Maven multi-module build into 5 shared library JARs (`domain-contracts`, `event-contracts`, `couchbase-documents`, `security-common`, `webflux-common`) and 6 deployable Spring Boot applications (`domain-command-service`, `domain-query-service`, `cdc-publisher-service`, `sse-stream-service`, `gameengine`, `aiplayer`).
- Replacing OpenAPI codegen (`openapi` module) with pure Java 25 records in `domain-contracts`.
- Replacing all Kafka producers/consumers (`gameevents`, `gamechanges`, `ssetopic`) with Reactive Redis Streams.
- Removing Couchbase `SseSession` persistence and stateful JWT DB lookups.
- Enforcing card-game visibility rules on both `domain-query-service` and `sse-stream-service`.

#### Out of Scope
- Spring Cloud Gateway or any API Gateway layer.
- Redis-based HTTP/SSE session storage.
- Frontend React client implementation (REST/SSE contract changes will be documented cleanly for the React client).
- Changes to Klaverjas game rules inside `GameEngineImpl`, `GameEngineRwImpl`, or `AiPlayer` heuristics.
- Kubernetes/Docker deployment manifests or Keycloak realm provisioning scripts.

### User Stories
- **As a player**, I want to join games, bid (`SAY`), play cards, and claim roem/verzaken via stateless JWT-authenticated endpoints so that moves are validated and persisted reliably without session affinity.
- **As a player**, I want my React client to hydrate initial state and recover from missed SSE events via `GET` snapshot endpoints (with entity CAS/versions) and `Last-Event-ID` replay so my table view is always consistent.
- **As a player**, I want my private hand to be visible only to me while a game is in progress (and never exposed to opponents over REST or SSE) so the game cannot be cheated via network inspection.
- **As a player**, I want AI players to automatically bid and play cards on their turns without stalling when a game state changes.
- **As an operator**, I want each microservice to have a single responsibility (command, query, CDC, SSE, gameengine, aiplayer) with RFC 7807 error responses and no Kafka infrastructure dependency.

### Functional Requirements
1. **Stateless Authentication & Authorization:**
   - Every HTTP service (`domain-command-service`, `domain-query-service`, `sse-stream-service`) validates Keycloak JWTs locally via `issuer-uri` / JWKS.
   - `realm_access.roles` and `resource_access.<client>.roles` map to Spring Security `ROLE_*` authorities.
   - Authenticated player ID is extracted purely from JWT claims (`sub` or configured `tenant_id`/player ID claim) without Couchbase queries.
2. **Command Operations (`domain-command-service`):**
   - Handles all mutating HTTP endpoints: create/delete `Game`, submit `GameEvent` (`PLAY_CARD`, `SAY`, `CLAIM_ROEM`, `CLAIM_VERZAKEN`, `OPEN_LAST_TRICK`, `CLOSE_LAST_TRICK`), create/play `Boom`, user onboarding/login (`loadUser`), update preferences, manage friend invites, submit feedback, and send user messages.
   - Direct Couchbase mutations enforce `@Version` optimistic locking (`409 Conflict` on mismatch).
   - Validated gameplay moves are published as `GameEventCommand` entries to Redis Stream `cardserver:game-events`.
3. **Query & Resync Operations (`domain-query-service`):**
   - Handles read-only `GET` endpoints for games, booms, users/friends/invites, and full initial hydration / resync snapshots.
   - Every returned entity includes its Couchbase `version` (CAS) so the client can reconcile snapshots with incoming SSE `EventEnvelope.version`.
4. **CDC Publication (`cdc-publisher-service`):**
   - Streams Couchbase document mutations and deletions via `java-dcp-client`.
   - Wraps mapped `domain-contracts` payloads into `EventEnvelope<T>` (`eventId`, `entityType`, `entityId`, `operation`, `version`, `payload`) and publishes to `cardserver:domain-events` using `XADD` with `MAXLEN ~`.
5. **Real-Time SSE Streaming (`sse-stream-service`):**
   - Tails `cardserver:domain-events` via reactive `XREAD`.
   - Replays missed events when `Last-Event-ID` is provided; emits `EventEnvelope` with `operation = RESYNC` when the requested ID has been evicted from the trimmed stream.
   - Applies backpressure, emits keep-alive heartbeats every 20 seconds, and closes the SSE stream cleanly before the JWT `exp` timestamp.
6. **Card-Game Visibility & Sanitization Rules (enforced at `domain-query-service` & `sse-stream-service`):**
   - **Private Hands (`Game.playerCard`):** While a game is not completed, `playerCard` MUST only include (a) cards owned by the authenticated player (`ownerIndex == players.indexOf(playerId)`) and (b) cards already played in `turns`. Unplayed opponent cards MUST be stripped. Once `completed == true`, all 32 cards may be revealed.
   - **Game & Boom Membership:** Only users listed in `players` or `creator` may receive `Game` or `Boom` updates.
   - **User PII:** Full `UserDto` (`email`, `subject`, `providerId`, `invites`, `lastLogin`) is returned only to the authenticated user themselves; other players only receive `PublicUserDto` (`id`, `displayName`, `name`, `photoURL`, `version`).
   - **Ephemeral Messages:** `UserMessageDto` events are delivered only to users in `recipients`.

### Non-Functional Requirements
- **Zero-dependency contracts:** `domain-contracts` must have zero Spring, Couchbase, or Security dependencies.
- **No Couchbase in `sse-stream-service`:** `sse-stream-service` must depend only on WebFlux, `security-common`, `webflux-common`, `event-contracts`, and Reactive Redis.
- **Error format:** All HTTP errors conform to RFC 7807 `ProblemDetail`.
- **Code quality:** All modules must continue to pass existing Maven Checkstyle (`checkstyle.xml`) and SpotBugs (`spotbugs-exclude.xml`) checks on Java 25.

# Technical Design

### Current Implementation
The current repository is an 8-module Maven project (`pom.xml`, Java 25, Spring Boot 4.0.2):
- `api`: Monolithic WebFlux REST app combining both read and write endpoints (`GameController`, `BoomController`, `UserController`, `AuthController`, `FeedbackController`, `PingPongController`, `VersionController`, `CacheController`, `DebugController`), stateful `MyJwtAuthenticationConverter` (locks/updates Couchbase `UserRepository` on every request), and Kafka producers.
- `stream`: WebFlux SSE app (`SubscribeController`, `SseEmitterRepositoryImpl`) that consumes Kafka `ssetopic`, queries Couchbase directly for initial cache hydration (`UserRepository`, `GameRepository`, `BoomRepository`), persists `SseSession` documents in Couchbase, and duplicates `MyJwtAuthenticationConverter`.
- `gameengine`: Headless Spring Boot app (`WorkerImpl`, `GameEngineRwImpl`, `KafkaEventListenerImpl`) consuming Kafka `gameevents`, scheduling delayed moves in a `PriorityQueue`, locking/updating `Game` in Couchbase, and publishing to Kafka `gamechanges` and `ssetopic`.
- `aiplayer`: Headless Spring Boot app (`AiWorkerImpl`, `AiPlayer`, `KafkaEventListenerImpl`) consuming Kafka `gamechanges`, computing Klaverjas bids/cards, and publishing delayed `GameEvent`s to Kafka `gameevents`.
- `couchbase`: `@Document` entities (`BaseEntity` with `@Version`, `Game`, `Boom`, `User`, `Feedback`, `SseSession`), reactive repositories, and read-only `GameEngine`/`GameEngineImpl`.
- `openapi`: `api.yaml` OpenAPI codegen POJOs (`nl.appsource.generated.openapi.model.*`), `KafkaTopics`, `KafkaSender`, `SseEventSender`, `MyServerSentEvent`.
- `converters`: MapStruct/Spring converters between Couchbase entities and OpenAPI POJOs (`GameToOpenApiConverter` currently leaks all 32 `playerCard` entries to every player).
- `utils`: `IDTYPE`, `Utils` (ID generation, AI player ID helpers).

### Key Decisions
1. **Redis-Driven `gameengine` Pipeline:** `domain-command-service` handles CRUD mutations directly in Couchbase and publishes validated `GameEventCommand` moves to `cardserver:game-events`. `gameengine` remains the sole mutator of gameplay state (preserving its delayed execution `PriorityQueue` and locking semantics). `cdc-publisher-service` streams all Couchbase mutations (`Game`, `Boom`, `User`) via DCP to `cardserver:domain-events`, which both `sse-stream-service` and `aiplayer` consume.
   - *Rationale:* Preserves single-writer safety for concurrent card plays and delayed AI turns while decoupling all services via Reactive Redis Streams and eliminating Kafka.
2. **Sanitize Private Hands at Egress:** `cdc-publisher-service` publishes full `GameDto` (including full `playerCard`) onto the internal `cardserver:domain-events` Redis Stream. `sse-stream-service` and `domain-query-service` strip unplayed opponent cards per authenticated `playerId` before sending anything to clients.
   - *Rationale:* Allows `aiplayer` to evaluate AI hands directly from `cardserver:domain-events` without extra Couchbase reads, while guaranteeing zero leakage to human clients.
3. **Pure Java Records in `domain-contracts`:** Replace `openapi-generator-maven-plugin` POJOs with hand-crafted Java 25 records in `domain-contracts` and standard Spring WebFlux `@RestController` endpoints.
   - *Rationale:* Enforces zero Spring/Couchbase/Security dependencies in `domain-contracts` and eliminates double-mapping boilerplate.
4. **Stateless Keycloak JWT Validation:** Remove DB lookups from JWT authentication. Extract `playerId` directly from JWT `sub` (or configurable `tenant_id` claim) and map `realm_access.roles` + `resource_access.<client>.roles` to `ROLE_*`. Move user creation/lastLogin update exclusively to `POST /api/v1/auth/load-user` in `domain-command-service`.
5. **Ephemeral Messages over Redis Streams:** Non-persisted notifications (`MessageEvent` from `gameengine` claim-verzaken/errors and `UserService.usersMessage`) are published as `EventEnvelope<UserMessageDto>` (`entityType = MESSAGE`, `operation = UPSERT`) directly to `cardserver:domain-events`.

### Class-to-Module Mapping
| Existing Module / Class | Target Module | Action / Notes |
|---|---|---|
| `utils`: `IDTYPE`, `Utils` | `domain-contracts` | Move pure ID & AI-player helpers (zero Spring deps). |
| `openapi`: generated POJOs (`Game`, `Boom`, `User`, `GameEvent`, `Card`, `Suit`, etc.) | `domain-contracts` | Replace with pure Java 25 records & enums (`GameDto`, `BoomDto`, `UserDto`, `PublicUserDto`, `GameEventCommand`, etc.). |
| `openapi`: `KafkaTopics`, `KafkaSender`, `SseEventSender`, `MyServerSentEvent` | `event-contracts` | Replace with `EventEnvelope<T>`, `OperationType`, `EntityType`, `RedisStreams`, and reactive Redis codecs. Remove Kafka completely. |
| `couchbase`: `BaseEntity`, `Game`, `Boom`, `User`, `Feedback`, `*Repository`, `GameEngine`, `GameEngineImpl` | `couchbase-documents` | Keep `@Document` entities (`@Version`/CAS) & reactive repos. Remove `SseSession` & `SseSessionRepository`. |
| `converters`: `GameToOpenApiConverter`, `BoomToOpenApiConverter`, `UserToOpenApiConverter` | `couchbase-documents` | Replace with `GameDocumentMapper`, `BoomDocumentMapper`, `UserDocumentMapper`, `FeedbackDocumentMapper` mapping to `domain-contracts`. |
| `api` & `stream`: `MyJwtAuthenticationConverter`, `WebfluxSecurityConfig`, `AbstractBaseController` | `security-common` | Replace with stateless `KeycloakReactiveJwtConverter`, `JwtClaimExtractor`, `AuthorizationPredicates`, and shared WebFlux Resource Server config. |
| `api` & `stream`: error handling, CORS, Jackson config | `webflux-common` | Consolidate into RFC 7807 `ProblemDetail` `ErrorWebExceptionHandler`, `CodecCustomizer`, and `CorsWebFilter`/CORS config. |
| `api` (writes): `AuthController.loadUser`, `GameController` (POST/DELETE), `BoomController` (POST), `UserController` (POST/PUT/DELETE), `FeedbackController`, write methods of `*ServiceImpl` | `domain-command-service` | WebFlux Resource Server + Reactive Couchbase + Reactive Redis (`XADD` to `cardserver:game-events` & `cardserver:domain-events`). |
| `api` (reads): `GameController` (GET), `BoomController` (GET), `UserController` (GET), `VersionController`, read methods of `*ServiceImpl` + new resync snapshot endpoint | `domain-query-service` | WebFlux Resource Server + Reactive Couchbase. Returns entity `version` (CAS) and applies `GameVisibilitySanitizer` & `UserVisibilitySanitizer`. |
| *(New)* Couchbase DCP listener | `cdc-publisher-service` | Headless Spring Boot + `java-dcp-client` + `couchbase-documents` + Reactive Redis (`XADD MAXLEN ~`). |
| `stream`: `SubscribeController`, `SseEmitterRepositoryImpl`, `KafkaEventListenerImpl` | `sse-stream-service` | WebFlux Resource Server + Reactive Redis only (no Couchbase). `XREAD` + `Last-Event-ID` replay + `RESYNC` + hand/PII sanitization + 20s heartbeat + JWT `exp` closure. |
| `gameengine`: `WorkerImpl`, `GameEngineRwImpl`, `KafkaEventListenerImpl` | `gameengine` | Replace Kafka listener/sender with Reactive Redis Stream consumer group (`XREADGROUP`/`XACK` on `cardserver:game-events`). |
| `aiplayer`: `AiWorkerImpl`, `AiPlayer`, `KafkaEventListenerImpl` | `aiplayer` | Replace Kafka listener/sender with Reactive Redis Stream consumer group on `cardserver:domain-events` and `XADD` to `cardserver:game-events`. |
| `api`: `PingPongController`, `CacheController`, `DebugController` | Removed / Replaced | Replace health/ping with Spring Boot Actuator; remove debug/cache endpoints. |

### Proposed Changes
1. **Shared Libraries:** Build the 5 shared JARs with strict acyclic dependencies:
   - `domain-contracts` (no internal or Spring deps)
   - `event-contracts` -> `domain-contracts`
   - `couchbase-documents` -> `domain-contracts`
   - `security-common` (Spring Security OAuth2 Resource Server WebFlux)
   - `webflux-common` (Spring WebFlux + Jackson)
2. **CDC Publisher (`cdc-publisher-service`):**
   - Uses `com.couchbase.client:java-dcp-client` (`Client.builder()...build()`) started on `ApplicationReadyEvent` and stopped on `@PreDestroy`.
   - Handles `dataEventHandler` (`DcpMutationMessage` -> `OperationType.UPSERT`, `DcpDeletionMessage`/`DcpExpirationMessage` -> `OperationType.DELETE`).
   - Deserializes document bytes into `Game`/`Boom`/`User` (filtering out internal/unknown types), maps via `couchbase-documents` mappers to `domain-contracts`, wraps in `EventEnvelope` with `version = cas`, and publishes via `ReactiveRedisTemplate.opsForStream().add(...)` with `XAddOptions.maxlen(maxLen).approximateTrimming(true)`.
3. **CQRS Split (`domain-command-service` & `domain-query-service`):**
   - `domain-command-service` validates JWT identity and player authorization via `security-common`, executes Couchbase CRUD mutations with `@Version` CAS checks, and publishes `GameEventCommand` to `cardserver:game-events`.
   - `domain-query-service` provides `GET /api/v1/games`, `GET /api/v1/games/{id}`, `GET /api/v1/booms`, `GET /api/v1/booms/{id}`, `GET /api/v1/users/{id}`, `GET /api/v1/users/me/invites`, and `GET /api/v1/resync` (returning the authenticated player's sanitized games, booms, self profile, and friends with their CAS `version`s).
4. **SSE Stream Service (`sse-stream-service`):**
   - Exposes `GET /api/v1/stream/events` accepting optional `Last-Event-ID` header.
   - If `Last-Event-ID` is present, checks stream bounds via `XINFO STREAM` (or first entry ID via `XRANGE ... COUNT 1`): if `Last-Event-ID` is older than the earliest retained entry, immediately emits an `EventEnvelope` with `operation = RESYNC` before streaming live events; otherwise replays from `Last-Event-ID` via `XREAD`.
   - Filters every `EventEnvelope` per authenticated `playerId` and runs `GameVisibilitySanitizer` / `UserVisibilitySanitizer`.
   - Merges a `Flux.interval(Duration.ofSeconds(20))` SSE comment/heartbeat, applies `.onBackpressureBuffer(256, BufferOverflowStrategy.DROP_OLDEST)`, and terminates cleanly via `.takeUntilOther(Mono.delay(remainingUntilExpMinusBuffer))` before JWT `exp`.
5. **`gameengine` & `aiplayer` Migration:**
   - `gameengine` creates/joins Redis Stream consumer group `gameengine-group` on `cardserver:game-events`, schedules incoming `GameEventCommand`s into its `PriorityQueue`, executes `GameEngineRwImpl` against Couchbase, and `XACK`s processed entries.
   - `aiplayer` creates/joins Redis Stream consumer group `aiplayer-group` on `cardserver:domain-events`, reacts to `GAME` `UPSERT` envelopes when `isAiSay()` or `isAiTurn()`, and `XADD`s delayed `GameEventCommand`s to `cardserver:game-events`.

### Data Models / Contracts
```java
// event-contracts
public enum OperationType { UPSERT, DELETE, RESYNC }

public enum EntityType { GAME, BOOM, USER, MESSAGE }

public record EventEnvelope<T>(
    String eventId,          // Redis Stream ID or UUID
    EntityType entityType,
    String entityId,
    OperationType operation,
    long version,            // Couchbase CAS / @Version
    T payload                // GameDto | BoomDto | UserDto | PublicUserDto | UserMessageDto | null
) {}

public final class RedisStreams {
    public static final String DOMAIN_EVENTS = "cardserver:domain-events";
    public static final String GAME_EVENTS   = "cardserver:game-events";
}
```

```java
// domain-contracts (key records)
public record GameDto(
    String id,
    long version,
    String creator,
    List<String> players,
    int dealer,
    Suit trump,
    GameVariant gameVariant,
    AiRisc aiRisc,
    String boomId,
    int dealCounter,
    boolean lastTrickOpen,
    boolean completed,
    Map<Integer, Boolean> say,
    List<Card> turns,
    Map<Card, Integer> playerCard, // Sanitized at egress: only requester's hand + played cards unless completed
    Instant created,
    Instant updated
) {}

public record PublicUserDto(String id, long version, String displayName, String name, String photoURL) {}

public record GameEventCommand(
    UUID uuid,
    String gameId,
    String userId,
    GameEventType eventType,
    Card card,
    Boolean say,
    long executionTime
) {}
```

```java
// security-common
public class KeycloakReactiveJwtConverter implements Converter<Jwt, Mono<AbstractAuthenticationToken>> {
    // Maps realm_access.roles and resource_access.<clientId>.roles -> SimpleGrantedAuthority("ROLE_" + role)
    // Purely stateless: zero DB or Redis calls
}
```

### Architecture Diagram
```mermaid
graph LR
  Client[React Client] -->|JWT Commands| Cmd[domain-command-service]
  Client -->|JWT GET & Resync| Qry[domain-query-service]
  Client <-->|JWT SSE + Last-Event-ID| SSE[sse-stream-service]

  KC[Keycloak JWKS] -.->|Local JWT Verify| Cmd
  KC -.->|Local JWT Verify| Qry
  KC -.->|Local JWT Verify| SSE

  Cmd -->|CRUD + CAS| CB[(Couchbase)]
  Qry -->|Reactive Reads| CB
  Cmd -->|XADD game-events| RS[(Redis Streams)]
  Cmd -->|XADD messages| RS

  RS -->|XREADGROUP game-events| GE[gameengine]
  GE -->|Lock + Mutate| CB
  GE -->|XADD messages| RS

  CB -->|DCP Stream| CDC[cdc-publisher-service]
  CDC -->|XADD MAXLEN ~ domain-events| RS

  RS -->|XREAD domain-events| SSE
  RS -->|XREADGROUP domain-events| AI[aiplayer]
  AI -->|XADD game-events| RS
```

### File Structure
```text
cardserver/
├── pom.xml                        (modified: new module list, Redis + DCP deps, remove Kafka)
├── domain-contracts/              (added: pure Java records, enums, ID/AI utils)
├── event-contracts/               (added: EventEnvelope, OperationType, RedisStreams, codecs)
├── couchbase-documents/           (added: @Document entities, reactive repos, mappers, GameEngine)
├── security-common/               (added: KeycloakReactiveJwtConverter, claim extractors, predicates)
├── webflux-common/                (added: RFC 7807 ErrorWebExceptionHandler, Jackson, CORS)
├── domain-command-service/        (added: write WebFlux Resource Server)
├── domain-query-service/          (added: read/resync WebFlux Resource Server + sanitizers)
├── cdc-publisher-service/         (added: headless Couchbase DCP -> Redis Streams publisher)
├── sse-stream-service/            (added: stateless SSE WebFlux Resource Server + sanitizers)
├── gameengine/                    (modified: Kafka -> Reactive Redis Streams)
└── aiplayer/                      (modified: Kafka -> Reactive Redis Streams)
(removed in final stage: api/, stream/, openapi/, converters/, couchbase/, utils/)
```

### Risks
- **DCP Stream Restart / Replay:** `cdc-publisher-service` restarting from `StreamFrom.NOW` could miss mutations during downtime. *Mitigation:* Persist/resume DCP `SessionState` or fall back to `StreamFrom.NOW` while emitting a `RESYNC` envelope on startup so connected SSE clients re-hydrate from `domain-query-service`.
- **Redis Stream Eviction (`MAXLEN ~`):** Long-disconnected clients sending an evicted `Last-Event-ID` would miss events. *Mitigation:* Compare `Last-Event-ID` against the stream's earliest retained entry ID; emit `EventEnvelope(..., OperationType.RESYNC, ...)` so the React client calls `GET /api/v1/resync`.
- **Optimistic Locking Conflicts (`@Version`/CAS):** Concurrent updates to `Boom` or `User` may trigger `OptimisticLockingFailureException`. *Mitigation:* Return RFC 7807 `409 Conflict` in `webflux-common` for client retries, and keep document locking / retry-backoff in `gameengine`.
- **Online Friends Presence (`SseSession` Removal):** The legacy `SseSession` Couchbase collection tracked online friends, which conflicts with the stateless SSE design. *Mitigation:* Remove `SseSession` from `couchbase-documents` and `sse-stream-service`; online presence is explicitly decoupled from SSE sessions.
- **Checkstyle / SpotBugs Strictness:** New modules inherit root Checkstyle/SpotBugs plugins. *Mitigation:* Run `mvn verify` at every stage to catch style or nullability issues immediately.

# Testing

### Validation Approach
- **Build & Static Analysis:** Run `mvn test` after each module stage and `mvn verify` (including Checkstyle and SpotBugs) upon completion to guarantee zero compilation, style, or bytecode-analysis regressions.
- **Reactive Unit & Slice Tests:** Use `reactor-test` (`StepVerifier`), `WebTestClient` with `SecurityMockServerConfigurers.mockJwt()`, and Mockito to test all reactive pipelines without requiring external Keycloak, Couchbase, or Redis clusters during unit verification.
- **Contract & Visibility Verification:** Explicitly assert JSON serialization of `EventEnvelope<T>` and `domain-contracts` records, and verify that opponent unplayed cards and user PII never appear in serialized REST or SSE payloads.

### Key Scenarios
1. **Stateless Keycloak JWT Conversion:** JWT with `realm_access.roles` (`["USER"]`) and `resource_access.cardserver.roles` (`["ADMIN"]`) maps to `ROLE_USER` and `ROLE_ADMIN`, extracts `sub`/`playerId`, and performs zero DB calls.
2. **Command + GameEngine + AI Flow:** Submitting `PLAY_CARD` to `domain-command-service` publishes `GameEventCommand` to `cardserver:game-events`; `gameengine` consumes, validates, and mutates `Game` in Couchbase; `cdc-publisher-service` publishes `EventEnvelope<GameDto>` (`UPSERT`, CAS version) to `cardserver:domain-events`; `aiplayer` consumes the envelope and publishes a delayed AI `GameEventCommand`.
3. **Query & Resync Snapshot:** `GET /api/v1/games/{id}` and `GET /api/v1/resync` return sanitized `GameDto`s with Couchbase CAS `version`s and `PublicUserDto` for friends.
4. **SSE Streaming & `Last-Event-ID` Replay:** Connecting to `GET /api/v1/stream/events` with a valid `Last-Event-ID` replays subsequent `EventEnvelope`s from Redis Streams and continues tailing live events.
5. **Private Hand Sanitization:** For a 4-player game in progress, player 0's `GameDto` (both from `domain-query-service` and `sse-stream-service`) contains only player 0's unplayed cards plus cards already in `turns`; once `completed == true`, all 32 cards are included.

### Edge Cases
- **Evicted `Last-Event-ID`:** When `Last-Event-ID` is older than the earliest ID in the `MAXLEN ~` trimmed Redis Stream, `sse-stream-service` emits an `OperationType.RESYNC` envelope.
- **JWT Expiry During Active SSE Stream:** Stream closes cleanly (completes without error) shortly before the JWT `exp` instant.
- **Keep-Alive & Backpressure:** Idle SSE stream emits a keep-alive heartbeat every 20 seconds; slow subscribers trigger bounded buffer overflow handling without unbounded memory growth.
- **Optimistic Locking Conflict:** Stale `@Version` on Couchbase save returns HTTP `409 Conflict` formatted as RFC 7807 `ProblemDetail`.
- **Unauthorized Game Access:** Player not in `game.players` or `game.creator` receives `403 Forbidden` from `domain-command-service`/`domain-query-service` and never receives that game's events from `sse-stream-service`.

### Test Changes
- **Add** unit tests in `domain-contracts`, `event-contracts`, `couchbase-documents`, `security-common`, `webflux-common`, `cdc-publisher-service`, `domain-command-service`, `domain-query-service`, and `sse-stream-service`.
- **Update** existing unit tests in `gameengine` and `aiplayer` to mock Reactive Redis Stream operations instead of Kafka.
- **Remove** obsolete tests belonging to deleted legacy modules (`api`, `stream`, `openapi`, `converters`, `couchbase`, `utils`).

# Delivery Steps

### ✓ Step 1: Scaffold shared contract and infrastructure libraries
The four foundational shared library modules compile with zero legacy dependencies and pass unit tests.

- Update root `pom.xml` to add `domain-contracts`, `event-contracts`, `security-common`, and `webflux-common` modules plus Spring Boot Reactive Redis (`spring-boot-starter-data-redis-reactive`) and `java-dcp-client` dependency management.
- Create `domain-contracts` containing pure Java 25 records and enums (`GameDto`, `BoomDto`, `UserDto`, `PublicUserDto`, `FeedbackDto`, `Card`, `Suit`, `GameVariant`, `AiRisc`, `ScreenOrientation`, `Theme`, `GameEventCommand`, `GameEventType`, `CreateGameRequest`, `CreateBoomRequest`, `UpdatePreferencesRequest`, `UserMessageDto`, `InvitesDto`) and pure utility helpers (`IDTYPE`, `Utils` from `utils`) with zero Spring/Couchbase/Security dependencies.
- Create `event-contracts` containing `EventEnvelope<T>`, `OperationType` (`UPSERT`, `DELETE`, `RESYNC`), `EntityType` (`GAME`, `BOOM`, `USER`, `MESSAGE`), Redis Stream key constants (`RedisStreams`), and Jackson-based reactive Redis Stream codecs/serializers.
- Create `security-common` containing stateless `KeycloakReactiveJwtConverter` (mapping `realm_access.roles` and `resource_access.<client>.roles` to `ROLE_*`), `JwtClaimExtractor` (`sub`, `tenant_id`/playerId, `exp`, `email`, `name`), `AuthorizationPredicates` (player-in-game, creator-only, self-only), and shared WebFlux Resource Server security configuration.
- Create `webflux-common` containing reactive RFC 7807 `ProblemDetail` `ErrorWebExceptionHandler`, Jackson `CodecCustomizer`, and configurable CORS setup.
- Add unit tests for record serialization, `EventEnvelope` codec round-trips, Keycloak JWT role/claim extraction, and RFC 7807 error responses.

### ✓ Step 2: Create couchbase-documents module with entities and mappers
`couchbase-documents` replaces the legacy `couchbase` and `converters` layers with reactive Couchbase `@Document` entities, `@Version` optimistic locking, and bidirectional mappers to `domain-contracts`.

- Create `couchbase-documents` module depending on `domain-contracts` and `spring-boot-starter-data-couchbase-reactive`.
- Move and refine `@Document` entities (`BaseEntity` with `@Version`, `Game`, `Boom`, `User`, `Feedback`) and reactive repositories (`GameRepository`, `BoomRepository`, `UserRepository`, `FeedbackRepository`, `ReactiveBaseEntityRepository`), dropping `SseSession` and `SseSessionRepository`.
- Keep read-only Klaverjas rule engine utilities (`GameEngine`, `GameEngineImpl`) in `couchbase-documents` (or pure helper classes using `domain-contracts`) so `domain-query-service`, `gameengine`, and `aiplayer` can evaluate game rules consistently.
- Implement pure mappers (`GameDocumentMapper`, `BoomDocumentMapper`, `UserDocumentMapper`, `FeedbackDocumentMapper`) converting between Couchbase `@Document` models and `domain-contracts` records (including `version`/CAS and public vs. private user projections).
- Add unit tests for all document-to-contract mappers and optimistic locking version propagation.

### ✓ Step 3: Implement cdc-publisher-service with Couchbase DCP and Redis Streams
`cdc-publisher-service` streams Couchbase mutations via DCP, maps them to `EventEnvelope`, and publishes them to Redis Streams with approximate trimming.

- Create headless Spring Boot application `cdc-publisher-service` depending on `domain-contracts`, `event-contracts`, `couchbase-documents`, `java-dcp-client`, and `spring-boot-starter-data-redis-reactive`.
- Implement `CouchbaseDcpStreamRunner` managing the `Client` lifecycle (`connect`, `startStreaming`, graceful `disconnect` on `@PreDestroy`), subscribing to mutations and deletions/expirations on the Couchbase bucket/collections.
- Implement `DcpDocumentMapper` to deserialize DCP JSON payloads by `_class` / collection into `GameDto`, `BoomDto`, or `UserDto`, wrapping them in `EventEnvelope` with `operation` (`UPSERT` / `DELETE`), `version` (DCP CAS), `entityType`, `entityId`, and `eventId`.
- Implement `RedisStreamEventPublisher` publishing envelopes via reactive `XADD` with `MAXLEN ~ <configuredMaxLen>` to `cardserver:domain-events`.
- Add unit and integration-style tests verifying DCP mutation/deletion mapping to `EventEnvelope` and `XADD` trimming arguments.

### ✓ Step 4: Split api into domain-command-service and domain-query-service
The monolithic `api` module is split cleanly into stateless `domain-command-service` (writes) and `domain-query-service` (reads + snapshots) with hand/PII sanitization.

- Create `domain-command-service` (WebFlux + `security-common` + `webflux-common` + `couchbase-documents` + `event-contracts` + Reactive Redis):
  - Implement write controllers (`GameCommandController`, `BoomCommandController`, `UserCommandController`, `FeedbackCommandController`, `AuthCommandController`) for create/delete game, `POST /game/{id}/event`, create/play boom, user login/upsert (`loadUser`), preferences, invites, feedback, and user messages.
  - Validate game-event permissions and publish `GameEventCommand` to `cardserver:game-events` via reactive `XADD`, and publish ephemeral `UserMessageDto` events to `cardserver:domain-events`.
  - Enforce `@Version` optimistic locking on Couchbase writes and map `OptimisticLockingFailureException` to HTTP `409 Conflict` RFC 7807 `ProblemDetail`.
- Create `domain-query-service` (WebFlux + `security-common` + `webflux-common` + `couchbase-documents`):
  - Implement read-only `GET` controllers (`GameQueryController`, `BoomQueryController`, `UserQueryController`, `ResyncController`, `VersionController`) returning `domain-contracts` records with entity `version` (CAS) for React hydration and resync snapshots.
  - Implement `GameVisibilitySanitizer` (stripping unplayed opponent cards from `playerCard` unless `completed == true`) and `UserVisibilitySanitizer` (returning `PublicUserDto` for other users, full `UserDto` only for self).
- Add WebFlux slice tests (`WebTestClient` with mock JWTs) covering stateless auth, role/player checks, hand/PII sanitization, and `409` conflict handling.

### ✓ Step 5: Implement stateless sse-stream-service with Redis Streams and sanitization
`sse-stream-service` delivers filtered, sanitized, backpressure-aware Server-Sent Events from Redis Streams with `Last-Event-ID` replay, heartbeats, and JWT-expiry closure.

- Create `sse-stream-service` (WebFlux + `security-common` + `webflux-common` + `event-contracts` + Reactive Redis, zero Couchbase dependencies).
- Implement `RedisStreamTailer` using reactive `XREAD` to tail `cardserver:domain-events`, supporting `Last-Event-ID` replay from the given Redis Stream ID and detecting evicted/missing IDs (comparing against `XINFO STREAM` first-entry ID) to emit an `OperationType.RESYNC` envelope.
- Implement `SseEventFilterAndSanitizer` enforcing per-player visibility:
  - `GAME`: deliver only if `playerId` is in `players` or `creator`; strip unplayed opponent cards from `playerCard` unless `completed == true`.
  - `BOOM`: deliver only if `playerId` is in `players` or `creator`.
  - `USER`: deliver full `UserDto` to self; deliver `PublicUserDto` (no `email`, `subject`, `providerId`, `invites`, `lastLogin`) to peers.
  - `MESSAGE`: deliver only if `playerId` is in `recipients`.
- Implement `SseStreamController` (`GET /api/v1/stream/events` with `Last-Event-ID` header) combining the sanitized event flux with 20s keep-alive heartbeats, bounded backpressure (`onBackpressureBuffer` / drop-oldest + resync), and `takeUntilOther(Mono.delay(untilJwtExpMinusBuffer))` for clean stream closure before JWT `exp`.
- Add reactive unit/slice tests using `StepVerifier` and `WebTestClient` for replay, evicted-ID resync, opponent-hand stripping, heartbeats, and pre-expiry termination.

### ✓ Step 6: Migrate gameengine and aiplayer to Redis Streams and remove Kafka and legacy modules
`gameengine` and `aiplayer` run entirely on Reactive Redis Streams, Kafka is completely removed from the repository, and legacy modules are deleted with a green full Maven build.

- Refactor `gameengine`:
  - Replace `KafkaEventListenerImpl` and `KafkaSender`/`SseEventSender` with a Reactive Redis Stream consumer group (`XREADGROUP` + `XACK`) on `cardserver:game-events`.
  - Keep `WorkerImpl`, `PriorityQueue` delayed execution, `GameEngineRwImpl`, and Couchbase document locking/optimistic updates; remove direct `SseEventSender` and `GAME_CHANGES` Kafka publishes (Couchbase writes are now fanned out automatically by `cdc-publisher-service`).
  - Publish ephemeral game/error `MessageEvent` notifications to `cardserver:domain-events` via Reactive Redis `XADD`.
- Refactor `aiplayer`:
  - Replace `KafkaEventListenerImpl` with a Reactive Redis Stream consumer group on `cardserver:domain-events` filtering for `EntityType.GAME` `UPSERT` envelopes where `isAiSay()` or `isAiTurn()`.
  - Publish delayed AI `GameEventCommand` actions via Reactive Redis `XADD` to `cardserver:game-events` using `domain-contracts`.
- Remove all Kafka dependencies (`spring-kafka`, `KafkaTopics`, `KafkaSender`, `SseEventSender`) and delete legacy modules (`api`, `stream`, `openapi`, `converters`, `couchbase`, `utils`) from root `pom.xml` and the repository.
- Run full `mvn verify` (including Checkstyle and SpotBugs across all modules) and update `gameengine` and `aiplayer` unit tests.