# CardServer Helm Chart

This Helm chart deploys the **CardServer** suite of microservices using the [BJW-S app-template / common helm template library](https://bjw-s-labs.github.io/helm-charts/).

## Overview

The suite consists of the following components:

| Component | Description | Business Port | Actuator Port | Probes |
|---|---|---|---|---|
| `aiplayer` | AI Bot Player daemon consuming game moves via Redis | N/A (worker) | 8086 | Liveness, Readiness, Startup (`/actuator/health/*`) |
| `cdc-publisher-service` | Couchbase Change Data Capture (CDC) publisher to Redis | N/A (worker) | 8084 | Liveness, Readiness, Startup (`/actuator/health/*`) |
| `domain-command-service` | Reactive command service for mutations and gameplay events | 8081 | 9081 | Liveness, Readiness, Startup (`/actuator/health/*`) |
| `domain-query-service` | Reactive query service for game status, users, and booms | 8082 | 9082 | Liveness, Readiness, Startup (`/actuator/health/*`) |
| `gameengine` | Core game rules and engine daemon | N/A (worker) | 8085 | Liveness, Readiness, Startup (`/actuator/health/*`) |
| `sse-stream-service` | Server-Sent Events (SSE) streaming service for live game updates | 8083 | 9083 | Liveness, Readiness, Startup (`/actuator/health/*`) |

## Dependencies

- **BJW-S Common Chart** (`v5.4.0`): The base library that powers resource generation.
- **Redis**: Shared messaging and cache backend.
- **Couchbase**: Document database for user and game data.
- **OpenID Connect / Keycloak**: Identity and access management provider.

## Installing the Chart

```bash
# Build chart dependencies if necessary
helm dependency build charts/cardserver

# Install the chart with a release name
helm install cardserver ./charts/cardserver
```

## Configuration

The `values.yaml` file exposes configuration options for the suite:

### Shared Configuration (`configMaps.config`)

| Key | Description | Default |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | Active Spring Boot profile | `production` |
| `REDIS_HOST` | Hostname of the Redis instance | `redis-stack.redis-stack.svc.cluster.local.` |
| `REDIS_PORT` | Port of the Redis instance | `6379` |
| `COUCHBASE_HOST` | Couchbase connection host/DNS name | `couchbase-0.couchbase-main...,couchbase-1...,couchbase-2...` |
| `COUCHBASE_BUCKET` | Couchbase bucket name (used by Spring Boot apps) | `cardserver` |
| `KEYCLOAK_ISSUER_URI` | Keycloak OpenID Connect issuer URL (used by Spring Security) | `https://auth.impl.nl/realms/klaversjassen` |
| `AUTH_ISSUER_URI` | Keycloak OpenID Connect issuer URL alias | `https://auth.impl.nl/realms/klaversjassen` |
| `AUTH_JWK_SET_URI` | OpenID Connect JWK set URL | `https://auth.impl.nl/realms/klaversjassen/protocol/openid-connect/certs` |

### Shared Secrets (`secrets.credentials`)

| Key | Description | Default |
|---|---|---|
| `COUCHBASE_USERNAME` | Couchbase credentials username | `cardserver` |
| `COUCHBASE_PASSWORD` | Couchbase credentials password | `cardserver` |

### Ingress (`ingress.main`, `ingress.command` & `ingress.stream`)

The Cardserver suite uses standard Kubernetes `Ingress` resources (`networking.k8s.io/v1`, `ingress.main`, `ingress.command`, and `ingress.stream`, enabled by default with `className: nginx-external`) to expose HTTP services under `api.klaversjassen.nl`:
- `/api/v1/stream` (`ingress.stream`, proxy buffering disabled and 3600s read/send timeouts) and `/schema/stream-api.yaml` → `sse-stream-service`
- `/api/v1/auth`, `/api/v1/feedback`, `/api/v1/users/messages`, `/schema/command-api.yaml`, plus regex-matched parameterized command paths (`/api/v1/games/{gameId}/events`, `/api/v1/booms/{boomId}/play`, `/api/v1/users/{userId}/preferences`, `/api/v1/users/{userId}/invites/{targetUserId}` via `ingress.command` with `nginx.ingress.kubernetes.io/use-regex: "true"`) → `domain-command-service`
- `/api/v1/resync`, `/version.json`, `/schema/query-api.yaml`, and fallback `/` → `domain-query-service`

Note: Standard Kubernetes `Ingress` matches by host and path only (not HTTP method). Shared CQRS paths (`/api/v1/games`, `/api/v1/booms`, `/api/v1/users/{userId}/invites`) fall through to `domain-query-service` unless separate subdomains or Gateway API `HTTPRoute` are used.
