---
sessionId: session-261218-112831-1oog
---

# CardServer Architecture & Requirements

## 1. Architectural Principles

- **Microservice Design:** Apply Separation of Concerns (SoC) and Single Responsibility Principle (SRP) across independently deployable reactive services, be as stateless as possible. Use declarative programming. Use Reactive Programming from reactor.
- **CQRS (Command Query Responsibility Segregation):** Separate write mutations (`domain-command-service`) from read/snapshot queries (`domain-query-service`), with asynchronous state processing (`gameengine`, `aiplayer`) and event-driven read propagation (`cdc-publisher-service`, `sse-stream-service`).
- **Event-Driven Messaging via Reactive Redis Streams:** Use Reactive Redis Streams (`cardserver:game-events`, `cardserver:domain-events`) as the sole event backbone (no Apache Kafka, no Spring Cloud Gateway).
- **Contract-First APIs & Shared Models:** Define HTTP and SSE contracts in `openapi/api.yaml` and share lightweight, framework-free DTOs (`domain-contracts`) and stream envelopes (`event-contracts`).
- **Defense-in-Depth Visibility:** Never leak private card hands or user PII over query or SSE endpoints; enforce per-player authorization and sanitization at every read/stream boundary.

---

## 2. System Topology & Module Boundaries

### Shared Libraries

| Module | Responsibility | Allowed Dependencies |
| --- | --- | --- |
| `domain-contracts` | Pure domain DTOs, enums, `GameState`, request/response models, ID utilities, and canonical `GameVisibilitySanitizer` | Jackson annotations, Jakarta Validation only — **zero** Spring, Couchbase, or Security dependencies |
| `game-rules` | Pure Klaverjas domain rules engine (`GameEngine`, `GameEngineImpl`) operating on `GameState` / `GameDto` | `domain-contracts` only — **zero** Spring, Couchbase, or Redis dependencies |
| `event-contracts` | `EventEnvelope<T>`, `EntityType`, `OperationType`, `SseEvent<T>`, `SseEventType`, stream & DLQ constants (`RedisStreams`), and JSON/map codecs | `domain-contracts`, Jackson only — **zero** Spring or Redis dependencies |
| `couchbase-documents` | Reactive Couchbase entities (`Game`, `Boom`, `User`, `Feedback`), repositories, and mappers | `domain-contracts`, Spring Data Couchbase (no Spring Security) |
| `security-common` | Shared stateless Keycloak OAuth2/OIDC JWT resource server config, role mapping, claim extraction, and authorization predicates | Spring Security WebFlux, OAuth2 Resource Server |
| `webflux-common` | Shared RFC 7807 `ProblemDetail` exception handler, `CardServerVersion` Git hash response header filter, and `/schema/{name}` OpenAPI endpoint | Spring WebFlux, Jackson |

### Deployable Microservices

| Service | Role | Exposure | Backing Stores / Streams |
| --- | --- | --- | --- |
| `domain-command-service` | Mutating HTTP API (commands) | HTTP `:8081` (Actuator `:9081`) | Couchbase (write), Redis (`cardserver:game-events`, `cardserver:domain-events`, `cardserver:user-subject-to-id`) |
| `domain-query-service` | Read-only HTTP API & resync snapshots | HTTP `:8082` (Actuator `:9082`) | Couchbase (read), Redis (`cardserver:user-subject-to-id`) |
| `sse-stream-service` | Real-time per-player SSE delivery | HTTP `:8083` (Actuator `:9083`) | Redis only (`cardserver:domain-events`, `cardserver:sse:*`, `cardserver:user-subject-to-id`) + fallback HTTP call to `domain-query-service`; **no Couchbase** |
| `cdc-publisher-service` | Couchbase DCP -> Redis Stream CDC publisher | Background worker (Actuator `:8084`) | Couchbase DCP, Redis (`cardserver:domain-events`) |
| `gameengine` | Klaverjas rules execution & state transitions | Background worker (Actuator `:8085`) | Redis (`cardserver:game-events` group `gameengine-group`, `cardserver:game-events:dlq`, `cardserver:domain-events`), Couchbase (locked read/write) |
| `aiplayer` | Automated AI bidding & card play | Background worker (Actuator `:8086`) | Redis only (`cardserver:domain-events` group `aiplayer-group`, `cardserver:domain-events:aiplayer-dlq`, `cardserver:game-events`); **no Couchbase** |

---

## 3. Core Technical Building Blocks

- **Stateless OAuth2/OIDC JWT Authentication:** All HTTP services (`domain-command-service`, `domain-query-service`, `sse-stream-service`) validate Keycloak JWTs locally via `issuer-uri` / JWKS (`NoOpServerSecurityContextRepository`, no Spring Security HTTP sessions, no API Gateway).
- **Canonical Player ID Resolution:** `security-common` extracts player IDs from JWT claims (`sub` or configured `player-id-claim`). To support legacy Couchbase user IDs, `domain-command-service` and `domain-query-service` resolve `sub -> userId` via Redis hash `cardserver:user-subject-to-id` with Couchbase lookup fallback, while `sse-stream-service` resolves via Redis hash with HTTP fallback to `domain-query-service` (`/api/v1/users/me`).
- **Reactive Couchbase with Optimistic & Pessimistic Concurrency:**
  - Direct mutations in `domain-command-service` enforce `@Version` / CAS optimistic locking (`409 Conflict` on mismatch).
  - Concurrent gameplay transitions in `gameengine` serialize per-game updates using Couchbase document locks (`lock` / `updateLocked` / `unLockNoSave`).
- **CDC + Reactive Redis Streams:**
  - `cardserver:game-events`: Command stream carrying `GameEventCommand` payloads from `domain-command-service` and `aiplayer` to `gameengine` (`gameengine-group`).
  - `cardserver:domain-events`: Domain event stream carrying `EventEnvelope<T>` (`eventId`, `entityType`, `entityId`, `operation`, `version`, `payload`, `schemaVersion`) published by `cdc-publisher-service` (via DCP), for ephemeral `MESSAGE` events by `domain-command-service` and `gameengine`, and for `PRESENCE` events (`PresenceDto`) by `sse-stream-service`, trimmed with `XADD MAXLEN ~`.
- **Redis-Backed SSE Session Tracking:** While HTTP authentication is strictly stateless JWT, `sse-stream-service` persists SSE connection state (`X-SSE-Session-Id`, `lastEventId`, heartbeat timestamps, expiry) in Redis (`cardserver:sse:sessions:*`, `cardserver:sse:player-sessions:*`) for cross-pod reconnection/resumption and active session tracking, degrading gracefully to an ephemeral in-memory session if Redis fails.
- **OpenAPI Contract-First Generation:** `openapi/api.yaml` is the single source of truth; HTTP services generate reactive Spring WebFlux API interfaces via `openapi-generator-maven-plugin` and serve their service schema at `/schema/{command,query,stream}-api.yaml`.

---

## 4. Functional Requirements

### 4.1 Authentication & Authorization
1. Every HTTP service validates Keycloak JWTs locally against the configured `issuer-uri` / `jwk-set-uri`.
2. `realm_access.roles` and `resource_access.<client>.roles` map to Spring Security `ROLE_*` authorities.
3. All `/api/v1/**` endpoints require authentication; only explicitly configured public `GET` paths (e.g., `/schema/**`, `/version.json`) and `OPTIONS` preflight requests are permitted without a token on the business port; all other paths (including `/actuator/**`) are denied by default. Actuator endpoints are served on a separate internal management port (`9081`–`9083`).
4. CORS exposes `CardServerVersion` and `X-SSE-Session-Id`.

### 4.2 Command Operations (`domain-command-service`)
1. Handles all mutating HTTP endpoints:
   - Create/delete `Game` and submit gameplay actions (`PLAY_CARD`, `SAY`, `CLAIM_ROEM`, `CLAIM_VERZAKEN`, `OPEN_LAST_TRICK`, `CLOSE_LAST_TRICK`).
   - Create/play `Boom`.
   - User onboarding/login (`loadUser`), update preferences, manage friend invites, submit feedback, and send user messages.
2. Enforces `@Version` optimistic locking on direct Couchbase mutations, returning `409 Conflict` on CAS mismatch.
3. Publishes validated gameplay moves as `GameEventCommand` entries to `cardserver:game-events`.
4. Publishes ephemeral `UserMessageDto` entries directly to `cardserver:domain-events` (`EntityType.MESSAGE`, `OperationType.UPSERT`).

### 4.3 Query & Resync Operations (`domain-query-service`)
1. Handles read-only `GET` endpoints for games, booms, users, friends/invites, service version (`/version.json`), and full initial hydration / resync snapshots (`/api/v1/resync`).
2. Includes the Couchbase `version` (CAS) on every returned entity so clients can reconcile snapshots against incoming SSE `EventEnvelope.version`.
3. Enforces all visibility and PII sanitization rules before returning responses.

### 4.4 CDC Publication (`cdc-publisher-service`)
1. Streams Couchbase document mutations and deletions via `java-dcp-client` with `FlowControlMode.MANUAL`, acknowledging DCP bytes only after Redis `XADD` completes (with retries) and restarting failed vBucket partitions on `onFailure`.
2. Maps domain documents (`Game`, `Boom`, `User`) into `domain-contracts` DTOs wrapped in `EventEnvelope<T>` (`UPSERT` / `DELETE`, with tracked document-type resolution for non-prefixed IDs) and publishes them to `cardserver:domain-events` using `XADD` with approximate trimming (`MAXLEN ~`).
3. Emits a `RESYNC` event synchronously on startup before starting DCP streaming when configured (`emitResyncOnStartup`) so connected clients can re-hydrate after a CDC restart.

### 4.5 Game Rules Engine (`gameengine`)
1. Consumes `cardserver:game-events` via Redis Streams consumer group `gameengine-group` using deterministic pod consumer names (`HOSTNAME`), periodic PEL recovery (`XPENDING`/`XCLAIM`), and DLQ routing (`cardserver:game-events:dlq`) for poison pills.
2. Executes incoming `GameEventCommand` entries immediately in a stateless reactive pipeline and acknowledges Redis (`XACK`) only after command execution completes.
3. Serializes per-game state transitions using Couchbase document locking (releasing locks cleanly on unchanged/filtered pipelines as well as errors/cancellations), enforces Klaverjas rules (`PLAY_CARD`, `SAY`, `CLAIM_ROEM`, `CLAIM_VERZAKEN`, `OPEN_LAST_TRICK`, `CLOSE_LAST_TRICK`), and updates associated `Boom` documents when applicable.
4. Publishes game/player feedback messages as ephemeral `EntityType.MESSAGE` events to `cardserver:domain-events` with `XADD MAXLEN ~`.

### 4.6 AI Player (`aiplayer`)
1. Consumes `cardserver:domain-events` via Redis Streams consumer group `aiplayer-group` using deterministic pod consumer names (`HOSTNAME`), periodic PEL recovery, and DLQ routing (`cardserver:domain-events:aiplayer-dlq`).
2. Reacts to `EntityType.GAME` `UPSERT` events for active, non-completed games (when `lastTrickOpen == false`) using the pure `game-rules` module (zero Couchbase dependency).
3. Offloads CPU-bound AI bidding (`SAY`) and card play (`PLAY_CARD`) heuristics onto `Schedulers.parallel()`, derives deterministic command UUIDs with bounded deduplication, and publishes `GameEventCommand` entries immediately to `cardserver:game-events` (`XADD MAXLEN ~`). Visual pacing of AI moves is handled on the client side.

### 4.7 Real-Time SSE Streaming (`sse-stream-service`)
1. Tails `cardserver:domain-events` via a single shared pod-level multicast `RedisStreamTailer` (`Sinks.many().multicast()`), using bounded per-client catch-up reads only when reconnecting with a `Last-Event-ID`.
2. Supports reconnection and replay via `Last-Event-ID` and/or `X-SSE-Session-Id` (resuming from the Redis-stored session cursor when `Last-Event-ID` is omitted).
3. Emits an `EventEnvelope` with `operation = RESYNC` when the requested `Last-Event-ID` is malformed or has been evicted from the trimmed Redis Stream.
4. Applies bounded backpressure (`onBackpressureBuffer` with `DROP_OLDEST`), emits an initial `heartbeat` SSE event (`operation = HEARTBEAT`, without an SSE `id`) and an initial `online_users` snapshot (`EntityType.ONLINE_USERS`, `OnlineUsersDto`) immediately upon connection, followed by periodic keep-alive heartbeats every 5 seconds (refreshing Redis session TTL), and cleanly terminates the stream before the JWT `exp` timestamp (minus configured buffer).
5. Publishes real-time player presence changes (`EntityType.PRESENCE`, `PresenceDto(userId, online)`) to `cardserver:domain-events` via `PresenceEventPublisher` / `RedisPresenceEventPublisher` (with `XADD MAXLEN ~`) when a player connects (`online = true`) and when their last active SSE session disconnects (`online = false`).
6. Enforces strict per-player filtering and sanitization on every outgoing event using the canonical `GameVisibilitySanitizer`.

---

## 5. Data Visibility & Privacy Rules

Enforced consistently at `domain-command-service` (command responses), `domain-query-service`, and `sse-stream-service` via the shared `GameVisibilitySanitizer` in `domain-contracts`:

- **Private Hands (`Game.playerCard`):** While `completed == false`, `playerCard` MUST contain only:
  1. Cards owned by the authenticated player (`ownerIndex == players.indexOf(playerId)`), and
  2. Cards already played in `turns`.
  Unplayed opponent cards MUST be stripped. Once `completed == true`, all 32 cards may be revealed.
- **Game & Boom Membership:** Only users listed in `players` or equal to `creator` may read or receive `Game` or `Boom` updates.
- **User PII:** Full `UserDto` (`email`, `subject`, `providerId`, `invites`, `lastLogin`, preferences) is returned only to the authenticated user themselves; other players receive only `PublicUserDto` (`id`, `displayName`, `name`, `photoURL`, `version`).
- **Ephemeral Messages:** `UserMessageDto` events (`EntityType.MESSAGE`) are delivered only to users listed in `recipients`.
- **Deletion Events (`OperationType.DELETE`):** Contain only `entityType`, `entityId`, and `version` (no document payload) so clients can evict deleted entities locally.

---

## 6. Non-Functional & Operational Requirements

- **Strict Module Isolation:**
  - `domain-contracts` MUST have zero Spring, Couchbase, or Security dependencies.
  - `sse-stream-service` MUST NOT depend on Couchbase; it depends only on WebFlux, `domain-contracts`, `event-contracts`, `security-common`, `webflux-common`, Actuator, and Reactive Redis.
- **Standardized Error Format:** All HTTP error responses MUST conform to RFC 7807 `ProblemDetail` (`application/problem+json`), including validation errors, authorization failures, and optimistic locking conflicts (`409 Conflict`).
- **Code Quality & Runtime:** All modules target Java 25 / Spring Boot 4 and MUST pass Maven Checkstyle (`checkstyle.xml`), SpotBugs (`spotbugs-exclude.xml`), and automated test suites.
- **Observability & Diagnostics:**
  - All HTTP services and background workers expose Spring Boot Actuator liveness (`/actuator/health/liveness`) and readiness (`/actuator/health/readiness`) probes on dedicated internal management/actuator ports (`9081`–`9083` for HTTP services, `8084`–`8086` for workers, backed by custom `ReactiveHealthIndicator`s on workers), and HTTP services include the `CardServerVersion` Git commit header on responses.
- **Zero-Downtime Deployment & Container Hardening:**
  - Microservices MUST support zero-downtime redeployments in Kubernetes (`RollingUpdate` with `maxUnavailable: 0`, `maxSurge: 1`, `replicas >= 2`, `PodDisruptionBudget` with `minAvailable: 1`, and node `topologySpreadConstraints`).
  - SSE ingress MUST disable proxy buffering (`proxy-buffering: "off"`) and configure extended read/send timeouts.
  - Containers run non-root with `allowPrivilegeEscalation: false`, all Linux capabilities dropped (`ALL`), and `RuntimeDefault` seccomp profile.

---

## 7. Known Gaps & Open Architectural Items

The following gaps currently exist between the target requirements above and the current implementation / Helm chart (`charts/cardserver/values.yaml`):

1. **Shared CQRS paths under standard Kubernetes Ingress:** Unique parameterized command paths (`/api/v1/games/{gameId}/events`, `/api/v1/booms/{boomId}/play`, `/api/v1/users/{userId}/preferences`, `/api/v1/users/{userId}/invites/{targetUserId}`) are routed to `domain-command-service` via `ingress.command` regex rules, but `domain-command-service` and `domain-query-service` still share `/api/v1/games` (`GET`/`POST`), `/api/v1/games/{gameId}` (`GET`/`DELETE`), `/api/v1/booms` (`GET`/`POST`), and `/api/v1/users/{userId}/invites` (`GET`/`POST`), differentiated only by HTTP method. Standard `networking.k8s.io/v1` Ingress cannot route by HTTP method, so these shared paths fall through to `domain-query-service` unless separate subdomains or Kubernetes Gateway API `HTTPRoute` are used.
2. **Broad delivery of `DELETE` SSE events:** Because Couchbase DCP deletions do not include the deleted document's `players`/`creator` list, `SseEventFilterAndSanitizer` broadcasts `OperationType.DELETE` envelopes (`entityType` + `entityId`, no payload) to all connected SSE clients. If strict ID-level privacy on deletions is required, membership metadata must be tracked separately or tombstoned before deletion.
3. **Legacy player ID resolution fallbacks:** `domain-command-service` and `domain-query-service` (via `CouchbasePlayerIdResolver` in `security-common`) still fall back to Couchbase, and `sse-stream-service` (via `RedisPlayerIdResolver`) still falls back to HTTP `GET /api/v1/users/{userId}` on `domain-query-service`, on Redis `cardserver:user-subject-to-id` cache miss. Once Keycloak tokens carry the canonical player ID claim directly, these fallbacks (and `security-common`'s optional `couchbase-documents`, `event-contracts`, and Redis dependencies) can be removed to make identity resolution purely JWT-based.

