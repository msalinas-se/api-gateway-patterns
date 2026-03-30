package com.demo.gateway.ratelimit;

import com.demo.gateway.util.JwtUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Rate limit key resolver: extracts the user ID from the trusted header
 * injected by the JWT filter.
 *
 * <p>The JWT filter runs first (order -100), validates the token, and sets
 * {@code X-User-Id}. By the time the RequestRateLimiter filter runs, the
 * userId header is guaranteed to be authentic.
 *
 * <p>This creates <b>per-user rate limiting</b> rather than per-IP.
 * Benefits:
 * <ul>
 *   <li>Shared IPs (corporate NAT, mobile carrier NAT) don't affect other users</li>
 *   <li>Users can't bypass limits by rotating IPs</li>
 *   <li>Rate limits can be tiered by plan (MOBILE=10/s, WEB=50/s, PREMIUM=200/s)</li>
 * </ul>
 *
 * <p>For unauthenticated paths, falls back to IP-based key.
 */
@Component("userKeyResolver")
@Slf4j
public class UserKeyResolver implements KeyResolver {

    @Override
    public Mono<String> resolve(ServerWebExchange exchange) {
        String userId = exchange.getRequest().getHeaders().getFirst(JwtUtil.HEADER_USER_ID);
        if (userId != null && !userId.isBlank()) {
            return Mono.just("user:" + userId);
        }
        // Fallback to IP for unauthenticated requests
        String ip = exchange.getRequest().getRemoteAddress() != null
            ? exchange.getRequest().getRemoteAddress().getAddress().getHostAddress()
            : "unknown";
        log.debug("[RATE_LIMIT] No userId header, using IP: {}", ip);
        return Mono.just("ip:" + ip);
    }
}
