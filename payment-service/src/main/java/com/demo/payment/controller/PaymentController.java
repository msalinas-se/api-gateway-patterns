package com.demo.payment.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Downstream payment service.
 *
 * <p>Receives requests that have already been:
 * <ul>
 *   <li>JWT-validated at the gateway</li>
 *   <li>Rate-limited per-user by plan</li>
 *   <li>Circuit-broken (requests arrive here only when the CB is CLOSED)</li>
 *   <li>Enriched with {@code X-User-Id}, {@code X-Correlation-Id}, {@code X-Request-Timestamp}</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/payments")
@Slf4j
public class PaymentController {

    /**
     * GET /api/payments/history — recent payment history.
     */
    @GetMapping("/history")
    public Map<String, Object> getPaymentHistory(
            @RequestHeader(value = "X-User-Id",      defaultValue = "unknown") String userId,
            @RequestHeader(value = "X-User-Plan",    defaultValue = "WEB")     String plan,
            @RequestHeader(value = "X-Correlation-Id", required = false)       String correlationId) {

        log.info("[PAYMENT] GET history userId={} correlationId={}", userId, correlationId);

        return Map.of(
            "userId",    userId,
            "payments",  buildPayments(userId),
            "total",     3,
            "timestamp", Instant.now().toString(),
            // Heavy fields stripped by MobileResponseFilter on /mobile/** routes
            "auditLog",      List.of("viewed:2026-03-28T10:00:00Z"),
            "rawData",       Map.of("legacySystem", "PAYMENTS_V1"),
            "fullHistory",   List.of("...", "large nested history objects", "..."),
            "internalNotes", "Account in good standing"
        );
    }

    /**
     * POST /api/payments/transfer — initiate a transfer.
     */
    @PostMapping("/transfer")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createTransfer(
            @RequestBody Map<String, Object> request,
            @RequestHeader(value = "X-User-Id",       defaultValue = "unknown") String userId,
            @RequestHeader(value = "X-Correlation-Id", required = false)        String correlationId,
            @RequestHeader(value = "X-Request-Timestamp", required = false)     String requestTimestamp) {

        log.info("[PAYMENT] POST transfer userId={} amount={} correlationId={}",
            userId, request.get("amount"), correlationId);

        String paymentId = "pay-" + UUID.randomUUID().toString().substring(0, 8);

        return Map.of(
            "paymentId",         paymentId,
            "userId",            userId,
            "status",            "PENDING",
            "amount",            request.getOrDefault("amount", "0"),
            "currency",          request.getOrDefault("currency", "USD"),
            "toAccount",         request.getOrDefault("toAccount", "unknown"),
            "correlationId",     correlationId != null ? correlationId : "none",
            "requestTimestamp",  requestTimestamp != null ? requestTimestamp : "unknown",
            "createdAt",         Instant.now().toString(),
            "note",              "Payment received at service — gateway handled auth, rate limiting, and circuit breaking"
        );
    }

    private List<Map<String, Object>> buildPayments(String userId) {
        return List.of(
            Map.of("id", "pay-001", "amount", new BigDecimal("500.00"),  "status", "COMPLETED", "date", "2026-03-27"),
            Map.of("id", "pay-002", "amount", new BigDecimal("1200.00"), "status", "COMPLETED", "date", "2026-03-26"),
            Map.of("id", "pay-003", "amount", new BigDecimal("75.50"),   "status", "PENDING",   "date", "2026-03-28")
        );
    }
}
