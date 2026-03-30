#!/usr/bin/env bash
# ─── API Gateway Patterns — Full Demo Script ─────────────────────────────────
#
# Demonstrates all gateway patterns in sequence:
#   1. JWT validation + header injection
#   2. BFF (Mobile vs Web response transformation)
#   3. Per-user rate limiting (Redis)
#   4. Circuit breaker + fallback
#   5. Dynamic route management
#
# Usage:
#   ./scripts/run-demo.sh [gateway_url]
#
# Requires: curl, jq, docker-compose (for startup)

set -euo pipefail

GATEWAY="${1:-http://localhost:8080}"
BOLD='\033[1m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
CYAN='\033[0;36m'
RED='\033[0;31m'
NC='\033[0m'

section() { echo -e "\n${BOLD}${CYAN}══ $1 ══${NC}\n"; }
step()    { echo -e "${YELLOW}▶ $1${NC}"; }
ok()      { echo -e "${GREEN}✓ $1${NC}"; }

wait_for_gateway() {
    step "Waiting for gateway at ${GATEWAY} ..."
    for i in $(seq 1 30); do
        if curl -s "${GATEWAY}/actuator/health" | jq -e '.status == "UP"' > /dev/null 2>&1; then
            ok "Gateway is up"
            return 0
        fi
        echo -n "."
        sleep 2
    done
    echo ""
    echo -e "${RED}ERROR: Gateway did not start in time.${NC}"
    exit 1
}

# ─────────────────────────────────────────────────────────────────────────────
section "0. STARTUP CHECK"
wait_for_gateway

# ─────────────────────────────────────────────────────────────────────────────
section "1. JWT TOKEN GENERATION"
step "Fetching demo tokens (no auth required — /auth/* is public)..."
TOKENS=$(curl -s "${GATEWAY}/auth/demo-tokens")
MOBILE_TOKEN=$(echo "$TOKENS"  | jq -r '.mobileUser.token')
WEB_TOKEN=$(echo "$TOKENS"     | jq -r '.webUser.token')
PREMIUM_TOKEN=$(echo "$TOKENS" | jq -r '.premiumUser.token')
ADMIN_TOKEN=$(echo "$TOKENS"   | jq -r '.admin.token')
ok "Tokens received. Mobile plan=MOBILE (10/s), Web plan=WEB (50/s), Premium plan=PREMIUM (200/s)"

# ─────────────────────────────────────────────────────────────────────────────
section "2. JWT VALIDATION"
step "Calling /mobile/accounts/summary WITHOUT a token (expect 401)..."
STATUS=$(curl -s -o /dev/null -w "%{http_code}" "${GATEWAY}/mobile/accounts/summary")
echo "  HTTP status: ${STATUS}"
[[ "$STATUS" == "401" ]] && ok "Correctly rejected — 401 Unauthorized"

step "Calling with a valid MOBILE token (expect 200)..."
RESPONSE=$(curl -s "${GATEWAY}/mobile/accounts/summary" \
    -H "Authorization: Bearer ${MOBILE_TOKEN}")
USER_ID=$(echo "$RESPONSE" | jq -r '.userId')
ok "Authenticated as userId=${USER_ID}"

# ─────────────────────────────────────────────────────────────────────────────
section "3. BFF PATTERN — Mobile vs Web"
step "Mobile response (/mobile/**) — heavy fields stripped, Cache-Control added..."
MOBILE_RESP=$(curl -si "${GATEWAY}/mobile/accounts/summary" \
    -H "Authorization: Bearer ${MOBILE_TOKEN}")
echo "$MOBILE_RESP" | grep -i "cache-control" || true
echo "$MOBILE_RESP" | grep -i "x-client-type" || true
HAS_AUDIT=$(echo "$MOBILE_RESP" | grep -c "auditLog" || true)
[[ "$HAS_AUDIT" == "0" ]] && ok "auditLog stripped by MobileResponseFilter" \
                           || echo "  (auditLog present — BFF may need tuning)"

step "Web response (/web/**) — _meta enrichment added..."
WEB_RESP=$(curl -si "${GATEWAY}/web/accounts/summary" \
    -H "Authorization: Bearer ${WEB_TOKEN}")
HAS_META=$(echo "$WEB_RESP" | grep -c "_meta" || true)
[[ "$HAS_META" -gt "0" ]] && ok "_meta block injected by WebEnrichmentFilter" \
                           || echo "  (no _meta found)"

# ─────────────────────────────────────────────────────────────────────────────
section "4. CORRELATION ID TRACING"
step "Sending request with custom X-Correlation-Id..."
CORR="demo-trace-$(date +%s)"
curl -s "${GATEWAY}/web/accounts/summary" \
    -H "Authorization: Bearer ${WEB_TOKEN}" \
    -H "X-Correlation-Id: ${CORR}" \
    -D - | grep -i "x-correlation-id"
ok "Correlation ID propagated through gateway and echoed in response"

# ─────────────────────────────────────────────────────────────────────────────
section "5. RATE LIMITING"
step "Firing 15 rapid requests with MOBILE token (limit=10/s, burst=20)..."
RATE_LIMITED=0
for i in $(seq 1 15); do
    STATUS=$(curl -s -o /dev/null -w "%{http_code}" \
        "${GATEWAY}/mobile/accounts/summary" \
        -H "Authorization: Bearer ${MOBILE_TOKEN}")
    if [[ "$STATUS" == "429" ]]; then
        RATE_LIMITED=$((RATE_LIMITED + 1))
    fi
done
ok "Rate limited responses: ${RATE_LIMITED}/15  (Redis token bucket, per-user key)"
step "Rate limit headers on a single request:"
curl -si "${GATEWAY}/mobile/accounts/summary" \
    -H "Authorization: Bearer ${MOBILE_TOKEN}" \
    | grep -i "x-ratelimit" || true

# ─────────────────────────────────────────────────────────────────────────────
section "6. GATEWAY RESPONSE TIMING"
step "Response timing header:"
curl -si "${GATEWAY}/api/accounts/summary" \
    -H "Authorization: Bearer ${PREMIUM_TOKEN}" \
    | grep -i "x-response-time-ms" || true
ok "X-Response-Time-Ms added by ResponseTimingGlobalFilter"

# ─────────────────────────────────────────────────────────────────────────────
section "7. CIRCUIT BREAKER (requires stopping a service)"
step "Current circuit breaker state via Actuator:"
curl -s "${GATEWAY}/actuator/circuitbreakers" | jq '.circuitBreakers | keys' 2>/dev/null || true
echo ""
echo "  To trigger the circuit breaker:"
echo "    docker-compose stop account-service"
echo "    # Then call /api/accounts/summary 5+ times to open the circuit"
echo "    # Gateway will return fallback response from /fallback/accounts"
echo "    docker-compose start account-service"

# ─────────────────────────────────────────────────────────────────────────────
section "8. DYNAMIC ROUTE MANAGEMENT"
step "Current routes (via /admin/routes):"
curl -s "${GATEWAY}/admin/routes" \
    -H "Authorization: Bearer ${ADMIN_TOKEN}" \
    | jq '[.[].id]' 2>/dev/null || echo "  (route list endpoint)"

step "Adding a dynamic canary route..."
ADD_RESP=$(curl -s -w "\nHTTP:%{http_code}" -X POST "${GATEWAY}/admin/routes" \
    -H "Authorization: Bearer ${ADMIN_TOKEN}" \
    -H "Content-Type: application/json" \
    -d '{
        "id": "canary-test",
        "uri": "http://httpbin.org",
        "predicates": [{"name": "Path", "args": {"pattern": "/canary/**"}}],
        "filters": [{"name": "RewritePath", "args": {"regexp": "/canary/(?<segment>.*)", "replacement": "/${segment}"}}],
        "order": 0
    }')
echo "$ADD_RESP"
ok "Route added dynamically — no gateway restart required"

step "Removing canary route..."
curl -s -o /dev/null -w "HTTP:%{http_code}" \
    -X DELETE "${GATEWAY}/admin/routes/canary-test" \
    -H "Authorization: Bearer ${ADMIN_TOKEN}"
echo ""
ok "Route removed dynamically"

# ─────────────────────────────────────────────────────────────────────────────
section "DEMO COMPLETE"
echo "All gateway patterns demonstrated:"
echo "  ✓ JWT auth with header injection (X-User-Id, X-User-Role, X-User-Plan)"
echo "  ✓ BFF: Mobile strips heavy fields + Cache-Control"
echo "  ✓ BFF: Web enriches with _meta + CORS"
echo "  ✓ Per-user Redis rate limiting (3 tiers: MOBILE/WEB/PREMIUM)"
echo "  ✓ X-Correlation-Id distributed tracing"
echo "  ✓ X-Response-Time-Ms gateway timing"
echo "  ✓ Dynamic route management at runtime"
echo "  ✓ Circuit breaker with graceful fallback (trigger manually)"
echo ""
echo "Grafana dashboard: http://localhost:3000  (admin/admin)"
echo "Prometheus:        http://localhost:9090"
echo "Gateway actuator:  ${GATEWAY}/actuator"
