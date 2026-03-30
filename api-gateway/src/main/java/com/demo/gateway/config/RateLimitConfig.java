package com.demo.gateway.config;

import com.demo.gateway.ratelimit.UserKeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

/**
 * Redis-backed per-user rate limiter configuration.
 *
 * <p>Three tiers matching the BFF client types:
 * <ul>
 *   <li><b>MOBILE</b> — 10 req/s, burst 20 (conservative for battery/bandwidth)</li>
 *   <li><b>WEB</b>    — 50 req/s, burst 100 (standard web dashboard)</li>
 *   <li><b>PREMIUM</b> — 200 req/s, burst 400 (direct API / high-volume integrations)</li>
 * </ul>
 *
 * <p>Rate limit keys are resolved per-user by {@link UserKeyResolver} using the
 * trusted {@code X-User-Id} header injected by the JWT filter.
 *
 * <p>Redis keys follow the pattern: {@code request_rate_limiter.{key}.tokens} and
 * {@code request_rate_limiter.{key}.timestamp}.
 *
 * <p>Route references use Spring bean name strings; these constants centralise them.
 */
@Configuration
public class RateLimitConfig {

    // ─── Bean name references used by RouteConfig ─────────────────────────────
    // Spring's RequestRateLimiter filter resolves beans by name from the application context.

    /** Bean name of the mobile {@link RedisRateLimiter}. */
    public static final String MOBILE_RATE_LIMITER_BEAN  = "mobileRateLimiter";

    /** Bean name of the web {@link RedisRateLimiter}. */
    public static final String WEB_RATE_LIMITER_BEAN     = "webRateLimiter";

    /** Bean name of the premium {@link RedisRateLimiter}. */
    public static final String PREMIUM_RATE_LIMITER_BEAN = "premiumRateLimiter";

    // Typed references for programmatic route builders
    static RedisRateLimiter MOBILE_RATE_LIMITER_REF;
    static RedisRateLimiter WEB_RATE_LIMITER_REF;
    static RedisRateLimiter PREMIUM_RATE_LIMITER_REF;
    static KeyResolver USER_KEY_RESOLVER_REF;

    /**
     * Mobile rate limiter: 10 tokens/s replenish rate, burst capacity 20.
     *
     * <p>Uses {@code includeHeaders=true} so the response includes:
     * {@code X-RateLimit-Remaining}, {@code X-RateLimit-Requested-Tokens}.
     */
    @Bean(MOBILE_RATE_LIMITER_BEAN)
    public RedisRateLimiter mobileRateLimiter() {
        RedisRateLimiter limiter = new RedisRateLimiter(10, 20, 1);
        limiter.setIncludeHeaders(true);
        MOBILE_RATE_LIMITER_REF = limiter;
        return limiter;
    }

    /**
     * Web rate limiter: 50 tokens/s replenish rate, burst capacity 100.
     */
    @Bean(WEB_RATE_LIMITER_BEAN)
    public RedisRateLimiter webRateLimiter() {
        RedisRateLimiter limiter = new RedisRateLimiter(50, 100, 1);
        limiter.setIncludeHeaders(true);
        WEB_RATE_LIMITER_REF = limiter;
        return limiter;
    }

    /**
     * Premium rate limiter: 200 tokens/s replenish rate, burst capacity 400.
     */
    @Bean(PREMIUM_RATE_LIMITER_BEAN)
    public RedisRateLimiter premiumRateLimiter() {
        RedisRateLimiter limiter = new RedisRateLimiter(200, 400, 1);
        limiter.setIncludeHeaders(true);
        PREMIUM_RATE_LIMITER_REF = limiter;
        return limiter;
    }

    /**
     * Per-user key resolver — primary bean so Spring Cloud Gateway picks it up
     * as the default when no explicit key resolver is specified.
     */
    @Bean
    @Primary
    public KeyResolver userKeyResolver(UserKeyResolver resolver) {
        USER_KEY_RESOLVER_REF = resolver;
        return resolver;
    }
}
