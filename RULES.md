---
sessionId: session-261218-112831-1oog
---

# CardServer Architecture & Requirements

## 1. Architectural Principles

- **Microservice Design:** Apply Separation of Concerns (SoC) and Single Responsibility Principle (SRP) across independently deployable reactive services.
- **CQRS (Command Query Responsibility Segregation):** Separate write mutations (`domain-command-service`) from read/snapshot queries (`domain-query-service`), with asynchronous state processing (`gameengine`, `aiplayer`) and event-driven read propagation (`cdc-publisher-service`, `sse-stream-service`).
- **Event-Driven Messaging via Reactive Redis Streams:** Use Reactive Redis Streams (`cardserver:game-events`, `cardserver:domain-events`) as the sole event backbone (no Apache Kafka, no Spring Cloud Gateway).
- **Contract-First APIs & Shared Models:** Define HTTP and SSE contracts in `openapi/api.yaml` and share lightweight, framework-free DTOs (`domain-contracts`) and stream envelopes (`event-contracts`).
- **Defense-in-Depth Visibility:** Never leak private card hands or user PII over query or SSE endpoints; enforce per-player authorization and sanitization at every read/stream boundary.

---

## 2. System Topology & Module Boundaries

### Shared Libraries

| Module | Responsibility | Allowed Dependencies |
| --- | --- | --- |
| `domain-contracts` | Pure domain DTOs, enums, request/response models, and ID utilities | Jackson annotations, Jakarta Validation only — **zero** Spring, Couchbase, or Security dependencies |
| `event-contracts` | `EventEnvelope<T>`, `EntityType`, `OperationType`, stream constants (`RedisStreams`), and Redis Stream codecs | `domain-contracts`, Jackson, Spring Data Redis (stream record mapping) |
| `couchbase-documents` | Reactive Couchbase entities (`Game`, `Boom`, `User`, `Feedback`), repositories, mappers, and core `GameEngine` logic | `domain-contracts`, Spring Data Couchbase |
| `security-common` | Shared stateless Keycloak OAuth2/OIDC JWT resource server config, role mapping, claim extraction, and authorization predicates | Spring Security WebFlux, OAuth2 Resource Server |
| `webflux-common` | Shared RFC 7807 `ProblemDetail` exception handler, `CardServerVersion` Git hash response header filter, and `/schema/{name}` OpenAPI endpoint | Spring WebFlux, Jackson |

### Deployable Microservices

| Service | Role | Exposure | Backing Stores / Streams |
| --- | --- | --- | --- |
| `domain-command-service` | Mutating HTTP API (commands) | HTTP `:8081` | Couchbase (write), Redis (`cardserver:game-events`, `cardserver:domain-events`, `cardserver:user-subject-to-id`) |
| `domain-query-service` | Read-only HTTP API & resync snapshots | HTTP `:8082` | Couchbase (read), Redis (`cardserver:user-subject-to-id`) |
| `sse-stream-service` | Real-time per-player SSE delivery | HTTP `:8083` | Redis only (`cardserver:domain-events`, `cardserver:sse:*`, `cardserver:user-subject-to-id`) + fallback HTTP call to `domain-query-service`; **no Couchbase** |
| `cdc-publisher-service` | Couchbase DCP -> Redis Stream CDC publisher | Background worker | Couchbase DCP, Redis (`cardserver:domain-events`) |
| `gameengine` | Klaverjas rules execution & state transitions | Background worker | Redis (`cardserver:game-events` group `gameengine-group`, `cardserver:domain-events`), Couchbase (locked read/write) |
| `aiplayer` | Automated AI bidding & card play | Background worker | Redis (`cardserver:domain-events` group `aiplayer-group`, `cardserver:game-events`) |

---

## 3. Core Technical Building Blocks

- **Stateless OAuth2/OIDC JWT Authentication:** All HTTP services (`domain-command-service`, `domain-query-service`, `sse-stream-service`) validate Keycloak JWTs locally via `issuer-uri` / JWKS (`NoOpServerSecurityContextRepository`, no Spring Security HTTP sessions, no API Gateway).
- **Canonical Player ID Resolution:** `security-common` extracts player IDs from JWT claims (`sub` or configured `player-id-claim`). To support legacy Couchbase user IDs, `domain-command-service` and `domain-query-service` resolve `sub -> userId` via Redis hash `cardserver:user-subject-to-id` with Couchbase lookup fallback, while `sse-stream-service` resolves via Redis hash with HTTP fallback to `domain-query-service` (`/api/v1/users/me`).
- **Reactive Couchbase with Optimistic & Pessimistic Concurrency:**
  - Direct mutations in `domain-command-service` enforce `@Version` / CAS optimistic locking (`409 Conflict` on mismatch).
  - Concurrent gameplay transitions in `gameengine` serialize per-game updates using Couchbase document locks (`lock` / `updateLocked` / `unLockNoSave`).
- **CDC + Reactive Redis Streams:**
  - `cardserver:game-events`: Command stream carrying `GameEventCommand` payloads from `domain-command-service` and `aiplayer` to `gameengine` (`gameengine-group`).
  - `cardserver:domain-events`: Domain event stream carrying `EventEnvelope<T>` (`eventId`, `entityType`, `entityId`, `operation`, `version`, `payload`) published by `cdc-publisher-service` (via DCP) and for ephemeral `MESSAGE` events by `domain-command-service` and `gameengine`, trimmed with `XADD MAXLEN ~`.
- **Redis-Backed SSE Session Tracking:** While HTTP authentication is strictly stateless JWT, `sse-stream-service` persists SSE connection state (`X-SSE-Session-Id`, `lastEventId`, heartbeat timestamps, expiry) in Redis (`cardserver:sse:sessions:*`, `cardserver:sse:player-sessions:*`) for cross-pod reconnection/resumption and active session tracking, degrading gracefully to an ephemeral in-memory session if Redis fails.
- **OpenAPI Contract-First Generation:** `openapi/api.yaml` is the single source of truth; HTTP services generate reactive Spring WebFlux API interfaces via `openapi-generator-maven-plugin` and serve their service schema at `/schema/{command,query,stream}-api.yaml`.

---

## 4. Functional Requirements

### 4.1 Authentication & Authorization
1. Every HTTP service validates Keycloak JWTs locally against the configured `issuer-uri` / `jwk-set-uri`.
2. `realm_access.roles` and `resource_access.<client>.roles` map to Spring Security `ROLE_*` authorities.
3. All `/api/v1/**` endpoints require authentication; only explicitly configured public `GET` paths (e.g., `/actuator/health/**`, `/schema/**`, `/version.json`) and `OPTIONS` preflight requests are permitted without a token; all other paths are denied by default.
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
1. Streams Couchbase document mutations and deletions via `java-dcp-client` with automatic flow control.
2. Maps domain documents (`Game`, `Boom`, `User`) into `domain-contracts` DTOs wrapped in `EventEnvelope<T>` (`UPSERT` / `DELETE`) and publishes them to `cardserver:domain-events` using `XADD` with approximate trimming (`MAXLEN ~`).
3. Emits a `RESYNC` event on startup when configured (`emitResyncOnStartup`) so connected clients can re-hydrate after a CDC restart.

### 4.5 Game Rules Engine (`gameengine`)
1. Consumes `cardserver:game-events` via Redis Streams consumer group `gameengine-group` to support horizontal scaling.
2. Respects `executionTime` scheduling on `GameEventCommand` (e.g., delayed AI moves).
3. Serializes per-game state transitions using Couchbase document locking, enforces Klaverjas rules (`PLAY_CARD`, `SAY`, `CLAIM_ROEM`, `CLAIM_VERZAKEN`, `OPEN_LAST_TRICK`, `CLOSE_LAST_TRICK`), and updates associated `Boom` documents when applicable.
4. Publishes game/player feedback messages as ephemeral `EntityType.MESSAGE` events to `cardserver:domain-events`.

### 4.6 AI Player (`aiplayer`)
1. Consumes `cardserver:domain-events` via Redis Streams consumer group `aiplayer-group` to support horizontal scaling.
2. Reacts to `EntityType.GAME` `UPSERT` events for active, non-completed games (when `lastTrickOpen == false`).
3. Computes AI bids (`SAY`) and card plays (`PLAY_CARD`) and publishes `GameEventCommand` entries with humanized `executionTime` delays to `cardserver:game-events`.

### 4.7 Real-Time SSE Streaming (`sse-stream-service`)
1. Tails `cardserver:domain-events` via reactive `XREAD`.
2. Supports reconnection and replay via `Last-Event-ID` and/or `X-SSE-Session-Id` (resuming from the Redis-stored session cursor when `Last-Event-ID` is omitted).
3. Emits an `EventEnvelope` with `operation = RESYNC` when the requested `Last-Event-ID` has been evicted from the trimmed Redis Stream.
4. Applies bounded backpressure (`onBackpressureBuffer` with `DROP_OLDEST`), emits an initial `heartbeat` SSE event (`operation = HEARTBEAT`, without an SSE `id`) immediately upon connection followed by periodic keep-alive heartbeats every 5 seconds (refreshing Redis session TTL), and cleanly terminates the stream before the JWT `exp` timestamp (minus configured buffer).
5. Enforces strict per-player filtering and sanitization on every outgoing event.

---

## 5. Data Visibility & Privacy Rules

Enforced consistently at both `domain-query-service` and `sse-stream-service`:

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
  - HTTP services expose Spring Boot Actuator liveness (`/actuator/health/liveness`) and readiness (`/actuator/health/readiness`) probes and include the `CardServerVersion` Git commit header on responses.
- **Zero-Downtime Deployment & Container Hardening:**
  - Microservices MUST support zero-downtime redeployments in Kubernetes (`RollingUpdate` with `maxUnavailable: 0`, `maxSurge: 1`, `replicas >= 2`, `PodDisruptionBudget` with `minAvailable: 1`, and node `topologySpreadConstraints`).
  - SSE ingress MUST disable proxy buffering (`proxy-buffering: "off"`) and configure extended read/send timeouts.
  - Containers run non-root with `allowPrivilegeEscalation: false`, all Linux capabilities dropped (`ALL`), and `RuntimeDefault` seccomp profile.

---

## 7. Known Gaps & Open Architectural Items

The following gaps currently exist between the target requirements above and the current implementation / Helm chart (`charts/cardserver/values.yaml`):

1. **Zero-downtime gap on `cdc-publisher-service`:** Currently deployed as a singleton (`replicas: 1`, `strategy: Recreate`) streaming from `StreamFrom.NOW` without DCP checkpointing or leader election. Redeploying causes a brief CDC interruption and triggers a `RESYNC` event. Achieving true zero-downtime requires active-passive leader election with persisted DCP checkpoints or vBucket sharding.
2. **Missing health probes on background workers:** `aiplayer`, `gameengine`, and `cdc-publisher-service` do not yet have Kubernetes `startup`, `liveness`, or `readiness` probes configured in `charts/cardserver/values.yaml`.
3. **In-memory delayed command queue in `gameengine`:** `GameEventStreamConsumer` acknowledges Redis Stream records before delayed commands (`executionTime` in the future, e.g., AI moves) execute from `WorkerImpl`'s in-memory `PriorityQueue`. A pod restart during a rolling update can drop pending delayed commands; moving delayed scheduling to Redis (e.g., sorted set) or delaying ACK until execution would eliminate this loss window.
4. **Shared CQRS paths under standard Kubernetes Ingress:** `domain-command-service` and `domain-query-service` share `/api/v1/games`, `/api/v1/booms`, and `/api/v1/users` paths differentiated only by HTTP method. Standard `networking.k8s.io/v1` Ingress cannot route by HTTP method, so shared paths fall through to `domain-query-service` unless separate subdomains or Kubernetes Gateway API `HTTPRoute` are used.
5. **Broad delivery of `DELETE` SSE events:** Because Couchbase DCP deletions do not include the deleted document's `players`/`creator` list, `SseEventFilterAndSanitizer` broadcasts `OperationType.DELETE` envelopes (`entityType` + `entityId`, no payload) to all connected SSE clients. If strict ID-level privacy on deletions is required, membership metadata must be tracked separately or tombstoned before deletion.
6. **Legacy player ID resolution fallbacks:** `domain-command-service`, `domain-query-service`, and `sse-stream-service` still fall back to Couchbase / HTTP `/api/v1/users/me` on Redis `cardserver:user-subject-to-id` cache miss. Once Keycloak tokens carry the canonical player ID claim directly, these fallbacks can be removed to make identity resolution purely JWT-based.

