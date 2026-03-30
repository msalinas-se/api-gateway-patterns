package com.demo.gateway.controller;

import com.demo.gateway.util.JwtUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Issues demo JWT tokens for testing all gateway features without an auth server.
 *
 * <p>This controller is on the PUBLIC_PATHS whitelist in {@link com.demo.gateway.filter.JwtAuthGlobalFilter}
 * so it does not require a token to call.
 *
 * <p><b>Usage:</b>
 * <pre>
 * # Get a mobile user token (plan=MOBILE, role=USER)
 * curl -X POST http://localhost:8080/auth/token \
 *      -H "Content-Type: application/json" \
 *      -d '{"userId":"user-123","role":"USER","plan":"MOBILE"}'
 *
 * # Get a premium token
 * curl -X POST http://localhost:8080/auth/token \
 *      -d '{"userId":"user-456","role":"USER","plan":"PREMIUM"}'
 *
 * # Then use it
 * curl http://localhost:8080/mobile/accounts/summary \
 *      -H "Authorization: Bearer <token>"
 * </pre>
 *
 * <p><b>Plans map to rate limits:</b>
 * <ul>
 *   <li>MOBILE  →  10 req/s</li>
 *   <li>WEB     →  50 req/s</li>
 *   <li>PREMIUM → 200 req/s</li>
 * </ul>
 */
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
@Slf4j
public class TokenController {

    private final JwtUtil jwtUtil;

    /**
     * Generate a demo JWT token with the given claims.
     *
     * @param request {@code userId} (required), {@code role} (default: USER),
     *                {@code plan} (default: WEB), {@code expiresInSeconds} (default: 3600)
     */
    @PostMapping("/token")
    public Map<String, Object> generateToken(@RequestBody TokenRequest request) {
        String userId  = request.userId() != null  ? request.userId()  : "demo-user";
        String role    = request.role()   != null  ? request.role()    : "USER";
        String plan    = request.plan()   != null  ? request.plan()    : "WEB";
        long   expires = request.expiresInSeconds() > 0 ? request.expiresInSeconds() : 3600L;

        String token = jwtUtil.generate(userId, role, plan, expires * 1000);
        log.info("[TOKEN] Issued demo token userId={} role={} plan={} expiresIn={}s", userId, role, plan, expires);

        return Map.of(
            "token",            token,
            "tokenType",        "Bearer",
            "userId",           userId,
            "role",             role,
            "plan",             plan,
            "expiresInSeconds", expires,
            "usage",            "Add to requests as: Authorization: Bearer " + token.substring(0, Math.min(20, token.length())) + "..."
        );
    }

    /**
     * Convenience: generate a set of demo tokens for all plans at once.
     * Useful for the demo script — a single call produces all test credentials.
     */
    @GetMapping("/demo-tokens")
    public Map<String, Object> demoTokens() {
        String mobileToken  = jwtUtil.generate("mobile-user-001",  "USER",  "MOBILE",  3_600_000L);
        String webToken     = jwtUtil.generate("web-user-001",     "USER",  "WEB",     3_600_000L);
        String premiumToken = jwtUtil.generate("premium-user-001", "USER",  "PREMIUM", 3_600_000L);
        String adminToken   = jwtUtil.generate("admin-001",        "ADMIN", "PREMIUM", 3_600_000L);

        return Map.of(
            "mobileUser",  Map.of("userId", "mobile-user-001",  "plan", "MOBILE",  "rateLimit", "10/s",  "token", mobileToken),
            "webUser",     Map.of("userId", "web-user-001",     "plan", "WEB",     "rateLimit", "50/s",  "token", webToken),
            "premiumUser", Map.of("userId", "premium-user-001", "plan", "PREMIUM", "rateLimit", "200/s", "token", premiumToken),
            "admin",       Map.of("userId", "admin-001",        "role", "ADMIN",   "plan", "PREMIUM",    "token", adminToken),
            "note", "Use these tokens in the Authorization: Bearer <token> header"
        );
    }

    public record TokenRequest(
        String userId,
        String role,
        String plan,
        long   expiresInSeconds
    ) {}
}
