#!/usr/bin/env bash
# ─── Generate demo JWT tokens via the gateway's /auth/demo-tokens endpoint ───
#
# Usage:
#   ./scripts/generate-jwt.sh [gateway_url]
#
# Default gateway URL: http://localhost:8080
#
# Requires: curl, jq

set -euo pipefail

GATEWAY="${1:-http://localhost:8080}"

echo "Fetching demo tokens from ${GATEWAY}/auth/demo-tokens ..."
echo ""

RESPONSE=$(curl -s "${GATEWAY}/auth/demo-tokens")

if ! echo "${RESPONSE}" | jq . > /dev/null 2>&1; then
    echo "ERROR: Could not reach gateway at ${GATEWAY}"
    echo "       Make sure the gateway is running: cd docker && docker-compose up"
    exit 1
fi

# Extract and display each token
MOBILE_TOKEN=$(echo "${RESPONSE}"  | jq -r '.mobileUser.token')
WEB_TOKEN=$(echo "${RESPONSE}"     | jq -r '.webUser.token')
PREMIUM_TOKEN=$(echo "${RESPONSE}" | jq -r '.premiumUser.token')
ADMIN_TOKEN=$(echo "${RESPONSE}"   | jq -r '.admin.token')

echo "┌─────────────────────────────────────────────────────────────────┐"
echo "│                     DEMO JWT TOKENS                             │"
echo "└─────────────────────────────────────────────────────────────────┘"
echo ""
echo "MOBILE USER (10 req/s via /mobile/**):"
echo "  export MOBILE_TOKEN='${MOBILE_TOKEN}'"
echo ""
echo "WEB USER (50 req/s via /web/**):"
echo "  export WEB_TOKEN='${WEB_TOKEN}'"
echo ""
echo "PREMIUM USER (200 req/s via /api/**):"
echo "  export PREMIUM_TOKEN='${PREMIUM_TOKEN}'"
echo ""
echo "ADMIN (role=ADMIN, 200 req/s):"
echo "  export ADMIN_TOKEN='${ADMIN_TOKEN}'"
echo ""
echo "Or generate a custom token:"
echo "  curl -s -X POST ${GATEWAY}/auth/token \\"
echo "       -H 'Content-Type: application/json' \\"
echo "       -d '{\"userId\":\"my-user\",\"role\":\"USER\",\"plan\":\"PREMIUM\",\"expiresInSeconds\":3600}'"
