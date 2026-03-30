package com.demo.account.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Downstream account service — simulates a real backend behind the API gateway.
 *
 * <p>Demonstrates that the gateway has already validated the JWT and injected
 * trusted headers ({@code X-User-Id}, {@code X-User-Role}, {@code X-User-Plan})
 * before this service is called. This service trusts those headers without
 * re-validating the JWT — auth is handled at the gateway boundary.
 *
 * <p>Also echoes {@code X-Correlation-Id} from the gateway for distributed tracing.
 */
@RestController
@RequestMapping("/api/accounts")
@Slf4j
public class AccountController {

    /**
     * GET /api/accounts/summary
     *
     * Returns account summary for the authenticated user.
     * The userId comes from the trusted header injected by the JWT gateway filter.
     */
    @GetMapping("/summary")
    public Map<String, Object> getAccountSummary(
            @RequestHeader(value = "X-User-Id",      defaultValue = "unknown") String userId,
            @RequestHeader(value = "X-User-Role",    defaultValue = "USER")    String role,
            @RequestHeader(value = "X-User-Plan",    defaultValue = "WEB")     String plan,
            @RequestHeader(value = "X-Correlation-Id", required = false)       String correlationId,
            @RequestHeader(value = "X-Forwarded-By", required = false)         String forwardedBy) {

        log.info("[ACCOUNT] GET summary userId={} correlationId={}", userId, correlationId);

        return Map.of(
            "userId",        userId,
            "plan",          plan,
            "totalBalance",  new BigDecimal("127450.00"),
            "accounts",      buildAccounts(userId),
            "lastUpdated",   Instant.now().toString(),
            "gatewayInfo",   Map.of(
                "forwardedBy",   forwardedBy != null ? forwardedBy : "direct",
                "correlationId", correlationId != null ? correlationId : "none",
                "note",          "JWT was validated at the gateway — this service trusts X-User-Id"
            ),
            // These fields are stripped by the MobileResponseFilter for /mobile/** routes
            "auditLog",      List.of("login:2026-03-28T10:00:00Z", "view:2026-03-28T10:01:00Z"),
            "internalNotes", "VIP customer since 2019",
            "debugInfo",     Map.of("serviceVersion", "1.0.0", "node", "account-service-1"),
            "rawData",       Map.of("legacyId", "ACC-" + userId, "migrationStatus", "COMPLETE"),
            "metadata",      Map.of("createdAt", "2019-06-01T00:00:00Z", "tier", plan)
        );
    }

    /**
     * GET /api/accounts/{accountId}
     * Returns details for a specific account.
     */
    @GetMapping("/{accountId}")
    public Map<String, Object> getAccount(
            @PathVariable String accountId,
            @RequestHeader(value = "X-User-Id", defaultValue = "unknown") String userId,
            @RequestHeader(value = "X-Correlation-Id", required = false)  String correlationId) {

        log.info("[ACCOUNT] GET account={} userId={} correlationId={}", accountId, userId, correlationId);

        return Map.of(
            "accountId",   accountId,
            "userId",      userId,
            "type",        "CHECKING",
            "balance",     new BigDecimal("45230.00"),
            "currency",    "USD",
            "status",      "ACTIVE",
            "lastUpdated", Instant.now().toString(),
            "auditLog",    List.of("opened:2020-01-15"),
            "internalNotes", "Platinum tier",
            "debugInfo",   Map.of("shardKey", accountId.hashCode() % 8)
        );
    }

    private List<Map<String, Object>> buildAccounts(String userId) {
        return List.of(
            Map.of("id", "acct-001-" + userId, "type", "CHECKING", "balance", new BigDecimal("45230.00"), "currency", "USD"),
            Map.of("id", "acct-002-" + userId, "type", "SAVINGS",  "balance", new BigDecimal("82220.00"), "currency", "USD")
        );
    }
}
