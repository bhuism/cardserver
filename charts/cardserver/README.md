# CardServer Helm Chart

This Helm chart deploys the **CardServer** suite of microservices using the [BJW-S app-template / common helm template library](https://bjw-s-labs.github.io/helm-charts/).

## Overview

The suite consists of the following components:

| Component | Description | Port | Probes |
|---|---|---|---|
| `aiplayer` | AI Bot Player daemon consuming game moves via Redis | N/A (worker) | N/A |
| `cdc-publisher-service` | Couchbase Change Data Capture (CDC) publisher to Redis | N/A (worker) | N/A |
| `domain-command-service` | Reactive command service for mutations and gameplay events | 8081 | Liveness, Readiness, Startup (/actuator/health) |
| `domain-query-service` | Reactive query service for game status, users, and booms | 8082 | Liveness, Readiness, Startup (/actuator/health) |
| `gameengine` | Core game rules and engine daemon | N/A (worker) | N/A |
| `sse-stream-service` | Server-Sent Events (SSE) streaming service for live game updates | 8083 | Liveness, Readiness, Startup (/actuator/health) |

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
| `KEYCLOAK_ISSUER_URI` | Keycloak OpenID Connect issuer URL (used by Spring Security) | `https://auth.odee.net/realms/cardserver` |
| `AUTH_ISSUER_URI` | Keycloak OpenID Connect issuer URL alias | `https://auth.odee.net/realms/cardserver` |
| `AUTH_JWK_SET_URI` | OpenID Connect JWK set URL | `https://auth.odee.net/realms/cardserver/protocol/openid-connect/certs` |

### Shared Secrets (`secrets.credentials`)

| Key | Description | Default |
|---|---|---|
| `COUCHBASE_USERNAME` | Couchbase credentials username | `cardserver` |
| `COUCHBASE_PASSWORD` | Couchbase credentials password | `cardserver` |

### Ingress and Routing

The Cardserver suite utilizes a CQRS architecture where command (write) and query (read) services share resource URL paths (e.g., `/api/v1/games`, `/api/v1/booms`, `/api/v1/users/me/invites`) differentiated primarily by HTTP method.

Standard Kubernetes Ingress routes solely by host and path prefix. When exposing the applications under a unified domain (such as `api2.klaversjassen.nl`):
- **Gateway API (`route.main`)**: Recommended. BJW-S common chart v5 includes native `HTTPRoute` support, which allows matching on HTTP verbs (`POST`/`PUT`/`DELETE` to `domain-command-service`, `GET` to `domain-query-service`, and `/api/v1/stream` to `sse-stream-service`).
- **Standard Ingress (`ingress.main`)**: Can be used when using separate hostnames/subdomains per role (e.g. `api-command.klaversjassen.nl` vs `api-query.klaversjassen.nl`), or when combined with ingress controller annotations (e.g., NGINX Ingress configuration snippets based on `$request_method`). Unique prefixes (`/api/v1/auth`, `/api/v1/feedback`, `/api/v1/stream`, `/api/v1/resync`, `/version.json`) are routed directly.
