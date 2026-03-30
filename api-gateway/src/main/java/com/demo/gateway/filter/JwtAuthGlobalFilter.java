package com.demo.gateway.filter;

import com.demo.gateway.util.JwtUtil;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Optional;

/**
 * Global JWT authentication filter — runs on EVERY request before any route filter.
 *
 * <p>Responsibilities:
 * <ol>
 *   <li>Extract {@code Authorization: Bearer <token>} header</li>
 *   <li>Validate signature, expiry, and required claims</li>
 *   <li>Inject user context as trusted headers into the downstream request:
 *       {@code X-User-Id}, {@code X-User-Role}, {@code X-User-Plan}</li>
 *   <li>Return 401 UNAUTHORIZED for invalid/missing tokens</li>
 * </ol>
 *
 * <p>Public paths (actuator health, token endpoint) bypass authentication.
 *
 * <p>Order {@code -100} ensures this runs before all route-level filters
 * (rate limiter, circuit breaker, etc.) so they can trust the injected headers.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class JwtAuthGlobalFilter implements GlobalFilter, Ordered {

    private static final List<String> PUBLIC_PATHS = List.of(
        "/actuator", "/auth/token", "/fallback"
    );

    private final JwtUtil jwtUtil;

    @Override
    public int getOrder() { return -100; }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getPath().value();

        // Skip auth for public paths
        if (PUBLIC_PATHS.stream().anyMatch(path::startsWith)) {
            return chain.filter(exchange);
        }

        String authHeader = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            log.warn("[JWT_FILTER] Missing Authorization header on {}", path);
            exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
            return exchange.getResponse().setComplete();
        }

        String token = authHeader.substring(7);
        Optional<Claims> claims = jwtUtil.parse(token);

        if (claims.isEmpty()) {
            exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
            return exchange.getResponse().setComplete();
        }

        Claims c = claims.get();
        String userId = c.get(JwtUtil.CLAIM_USER_ID, String.class);
        String role   = c.get(JwtUtil.CLAIM_ROLE, String.class);
        String plan   = c.get(JwtUtil.CLAIM_PLAN, String.class);

        log.debug("[JWT_FILTER] Authenticated userId={} role={} plan={} path={}", userId, role, plan, path);

        // Mutate the downstream request to include trusted user-context headers
        // Downstream services trust these without re-validating the JWT
        ServerHttpRequest mutatedRequest = exchange.getRequest().mutate()
            .header(JwtUtil.HEADER_USER_ID,   userId != null ? userId : "")
            .header(JwtUtil.HEADER_USER_ROLE, role   != null ? role   : "")
            .header(JwtUtil.HEADER_USER_PLAN, plan   != null ? plan   : "")
            // Remove the raw JWT from downstream — they don't need it
            .headers(h -> h.remove(HttpHeaders.AUTHORIZATION))
            .build();

        return chain.filter(exchange.mutate().request(mutatedRequest).build());
    }
}
