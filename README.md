# API Gateway Patterns

Spring Cloud Gateway implementation demonstrating production-grade patterns: BFF (Backend for Frontend), per-user Redis rate limiting, JWT validation with header injection, request/response transformation, circuit breaker with graceful fallback, and dynamic route management.

## Architecture

```
Client (Mobile / Web / API)
         │
         ▼
  ┌──────────────────────────────────────────────────────┐
  │                   API Gateway :8080                   │
  │                                                       │
  │  Global Filters (run on every request, ordered):      │
  │   -100  JwtAuthGlobalFilter       ← validates JWT,   │
  │                                     injects headers   │
  │    -90  CorrelationIdGlobalFilter ← X-Correlation-Id  │
  │  MAX-1  ResponseTimingGlobalFilter← X-Response-Time   │
  │                                                       │
  │  Route Filters (per-route):                          │
  │   RequestTransformFilter  ← adds X-Forwarded-By,     │
  │                              strips spoofable headers │
  │   MobileResponseFilter    ← strips heavy fields,     │
  │                              adds Cache-Control       │
  │   WebEnrichmentFilter     ← adds _meta block, CORS   │
  │   RequestRateLimiter      ← Redis token bucket       │
  │   CircuitBreaker          ← Resilience4j CB          │
  └──────────────────────────────────────────────────────┘
         │              │              │
         ▼              ▼              ▼
  account-service  payment-service  user-service
     :8081            :8082            :8083
```

## Patterns Implemented

### 1. JWT Validation + Trusted Header Injection
The gateway validates the JWT **once** at the edge. Downstream services receive pre-validated claims as trusted headers — no JWT parsing required downstream.

```
Authorization: Bearer <jwt>
        │
        ▼ JwtAuthGlobalFilter
X-User-Id:   user-123
X-User-Role: USER
X-User-Plan: PREMIUM
```

Public paths bypass auth: `/actuator/**`, `/auth/**`, `/fallback/**`

### 2. BFF Pattern — Mobile vs Web
Same downstream data, different presentation per client type.

**Mobile** (`/mobile/**`):
- Strips `auditLog`, `internalNotes`, `debugInfo`, `rawData`, `fullHistory`, `_embedded`, `links`, `metadata`
- Adds `Cache-Control: max-age=60`
- Adds `X-Client-Type: MOBILE`

**Web** (`/web/**`):
- Adds `_meta: {timestamp, version, correlationId}` to every JSON response
- Adds CORS headers
- Adds `X-Client-Type: WEB`

### 3. Per-User Redis Rate Limiting
Three-tier token bucket per user (`X-User-Id`), falls back to IP.

| Plan    | Route     | Rate     | Burst |
|---------|-----------|----------|-------|
| MOBILE  | `/mobile` | 10 req/s | 20    |
| WEB     | `/web`    | 50 req/s | 100   |
| PREMIUM | `/api`    | 200 req/s| 400   |

Response headers: `X-RateLimit-Remaining`, `X-RateLimit-Requested-Tokens`

### 4. Circuit Breaker + Graceful Fallback
Resilience4j circuit breaker per downstream service. Opens after 5 failures in a 10s window. Returns meaningful degraded responses (not generic 503):

- `/fallback/accounts` → empty accounts list with message
- `/fallback/payments` → RFC 9457 ProblemDetail (won't silently drop payments)
- `/fallback/users` → partial profile with userId from trusted header

### 5. Dynamic Route Management
Add/remove routes at runtime without restarting the gateway:

```bash
# Add a canary route
POST /admin/routes  (requires ADMIN role)
{
  "id": "canary-v2",
  "uri": "http://account-service-v2:8080",
  "predicates": [{"name": "Path", "args": {"pattern": "/canary/accounts/**"}}]
}

# Remove it
DELETE /admin/routes/canary-v2
```

### 6. Request/Response Transformation
`RequestTransformGatewayFilterFactory`:
- Adds `X-Forwarded-By: api-gateway`
- Adds `X-Request-Timestamp`
- **Removes** `X-Forwarded-User` (prevents header spoofing)

`ResponseTimingGlobalFilter`:
- Adds `X-Response-Time-Ms` to every response
- Adds `X-Gateway-Version`

### 7. Distributed Tracing Correlation
`CorrelationIdGlobalFilter` (order -90):
- Preserves incoming `X-Correlation-Id` or generates a new UUID
- Echoes it in the response header
- Propagates downstream so logs can be joined across services

## Quick Start

```bash
cd docker
docker-compose up --build
```

**Get demo tokens:**
```bash
curl http://localhost:8080/auth/demo-tokens | jq .

# Or run the script
./scripts/generate-jwt.sh
```

**Run the full demo:**
```bash
./scripts/run-demo.sh
```

## API Examples

```bash
# Get tokens
export TOKENS=$(curl -s http://localhost:8080/auth/demo-tokens)
export MOBILE_TOKEN=$(echo $TOKENS | jq -r '.mobileUser.token')
export WEB_TOKEN=$(echo $TOKENS | jq -r '.webUser.token')
export PREMIUM_TOKEN=$(echo $TOKENS | jq -r '.premiumUser.token')

# Mobile BFF — stripped response + Cache-Control
curl -si http://localhost:8080/mobile/accounts/summary \
     -H "Authorization: Bearer $MOBILE_TOKEN" | jq .

# Web BFF — _meta enrichment + CORS
curl -si http://localhost:8080/web/accounts/summary \
     -H "Authorization: Bearer $WEB_TOKEN" | jq .

# Direct API (premium rate limit)
curl http://localhost:8080/api/accounts/summary \
     -H "Authorization: Bearer $PREMIUM_TOKEN" | jq .

# Rate limit headers
curl -si http://localhost:8080/mobile/accounts/summary \
     -H "Authorization: Bearer $MOBILE_TOKEN" \
     | grep -i "x-ratelimit"

# Custom correlation ID
curl -si http://localhost:8080/web/payments/history \
     -H "Authorization: Bearer $WEB_TOKEN" \
     -H "X-Correlation-Id: my-trace-001"

# Create a payment (POST)
curl -X POST http://localhost:8080/api/payments/transfer \
     -H "Authorization: Bearer $PREMIUM_TOKEN" \
     -H "Content-Type: application/json" \
     -d '{"toAccount":"acct-999","amount":"500.00","currency":"USD"}'

# Dynamic route — add
curl -X POST http://localhost:8080/admin/routes \
     -H "Authorization: Bearer $(echo $TOKENS | jq -r '.admin.token')" \
     -H "Content-Type: application/json" \
     -d '{"id":"test-route","uri":"http://httpbin.org","predicates":[{"name":"Path","args":{"pattern":"/test/**"}}],"order":0}'

# Dynamic route — remove
curl -X DELETE http://localhost:8080/admin/routes/test-route \
     -H "Authorization: Bearer $(echo $TOKENS | jq -r '.admin.token')"
```

## Trigger the Circuit Breaker

```bash
# 1. Stop account-service
docker-compose stop account-service

# 2. Fire 6+ requests to open the circuit
for i in $(seq 1 6); do
  curl -s http://localhost:8080/api/accounts/summary \
       -H "Authorization: Bearer $PREMIUM_TOKEN" | jq .fallback
done
# Returns: true (fallback response — not a 503)

# 3. Check circuit state
curl -s http://localhost:8080/actuator/circuitbreakers | jq .

# 4. Restore service (circuit transitions OPEN → HALF_OPEN → CLOSED)
docker-compose start account-service
```

## Services

| Service         | Port | Routes              |
|----------------|------|---------------------|
| API Gateway     | 8080 | All (entry point)   |
| Account Service | 8081 | `/api/accounts/**`  |
| Payment Service | 8082 | `/api/payments/**`  |
| User Service    | 8083 | `/api/users/**`     |
| Redis           | 6379 | Rate limit storage  |
| Prometheus      | 9090 | Metrics             |
| Grafana         | 3000 | Dashboard (admin/admin) |

## Key Actuator Endpoints

```bash
GET /actuator/health            # Gateway + downstream health
GET /actuator/gateway/routes    # All configured routes
GET /actuator/circuitbreakers   # CB state per service
GET /actuator/metrics           # Prometheus-format metrics
```

## Tech Stack

- **Java 21** / Spring Boot 3.3
- **Spring Cloud Gateway 2023.0** (WebFlux / Netty — fully reactive)
- **Redis 7** — token bucket rate limiting (`spring-boot-starter-data-redis-reactive`)
- **Resilience4j** — circuit breaker (`spring-cloud-starter-circuitbreaker-reactor-resilience4j`)
- **jjwt 0.12** — JWT parsing and generation
- **Prometheus + Grafana** — observability
- **Docker Compose** — local stack
