---
sessionId: session-261218-112831-1oog
---

# Requirements


### Architectural

- **Use common microservice architecture principles, like Separation of Concerns and Single Responsibility Principle

### Overal technical blocks
- **Stateless OAuth2/OIDC security:** Replace the current DB-backed `MyJwtAuthenticationConverter` with local Keycloak JWKS JWT validation across all HTTP services (no Spring API Gateway, no Redis sessions).
- **CQRS split:** Separate write mutations (`domain-command-service`) from read/snapshot hydration (`domain-query-service`), both backed by reactive Couchbase with `@Version`/CAS optimistic locking.
- **CDC + Reactive Redis Streams:** Completely replace Apache Kafka with Reactive Redis Streams. Stream Couchbase mutations via DCP (`cdc-publisher-service`) into Redis Streams wrapped in a typed `EventEnvelope<T>`.
- **Zero-leak real-time SSE:** Deliver real-time updates via `sse-stream-service` supporting `Last-Event-ID` replay, evicted-ID `RESYNC`, 20s heartbeats, backpressure, pre-JWT-expiry stream closure, and strict per-player visibility sanitization (never leaking opponents' unplayed hands or user PII).
- Redis-based HTTP/SSE session storage.
- Use Stateless JWT authentication from keycloak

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
- **Redeploy of the microservices must be done with no downtime

