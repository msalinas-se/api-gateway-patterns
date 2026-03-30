package com.demo.user.controller;

import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.Map;

/**
 * Downstream user/profile service.
 *
 * <p>Demonstrates the full header injection chain: the gateway validated the JWT,
 * extracted userId/role/plan from its claims, and injected them as trusted headers.
 * This service only needs to read {@code X-User-Id} — no JWT parsing required.
 */
@RestController
@RequestMapping("/api/users")
@Slf4j
public class UserController {

    /**
     * GET /api/users/profile — current user profile.
     */
    @GetMapping("/profile")
    public Map<String, Object> getProfile(
            @RequestHeader(value = "X-User-Id",      defaultValue = "unknown") String userId,
            @RequestHeader(value = "X-User-Role",    defaultValue = "USER")    String role,
            @RequestHeader(value = "X-User-Plan",    defaultValue = "WEB")     String plan,
            @RequestHeader(value = "X-Correlation-Id", required = false)       String correlationId) {

        log.info("[USER] GET profile userId={} role={} plan={} correlationId={}", userId, role, plan, correlationId);

        return Map.of(
            "userId",       userId,
            "role",         role,
            "plan",         plan,
            "name",         "Demo User " + userId,
            "email",        userId + "@example.com",
            "preferences",  Map.of(
                "theme",     "dark",
                "currency",  "USD",
                "language",  "en-US",
                "notifications", Map.of("email", true, "push", true, "sms", false)
            ),
            "lastUpdated",  Instant.now().toString(),
            // Heavy fields stripped by MobileResponseFilter
            "auditLog",      java.util.List.of("login:2026-03-28T09:00:00Z"),
            "internalNotes", "Account created via web onboarding",
            "metadata",      Map.of("onboardingVersion", "v3", "signupSource", "organic"),
            "debugInfo",     Map.of("serviceVersion", "1.0.0", "datacenter", "us-west-2")
        );
    }

    /**
     * GET /api/users/{userId} — lookup a user by ID (admin use).
     */
    @GetMapping("/{userId}")
    public Map<String, Object> getUser(
            @PathVariable String userId,
            @RequestHeader(value = "X-User-Role", defaultValue = "USER") String callerRole) {

        // Downstream services can also do their own authz checks using gateway-injected headers
        if (!"ADMIN".equals(callerRole)) {
            throw new AccessDeniedException("Only ADMIN role can look up users by ID");
        }

        return Map.of(
            "userId",  userId,
            "name",    "User " + userId,
            "status",  "ACTIVE",
            "plan",    "WEB"
        );
    }

    @ResponseStatus(org.springframework.http.HttpStatus.FORBIDDEN)
    public static class AccessDeniedException extends RuntimeException {
        public AccessDeniedException(String message) { super(message); }
    }
}
