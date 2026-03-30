package com.demo.gateway.config;

import com.demo.gateway.bff.MobileResponseFilter;
import com.demo.gateway.bff.WebEnrichmentFilter;
import com.demo.gateway.filter.RequestTransformGatewayFilterFactory;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Programmatic route configuration demonstrating three patterns:
 *
 * <ol>
 *   <li><b>Mobile BFF routes</b> (/mobile/**) — strips heavy fields, adds cache headers</li>
 *   <li><b>Web BFF routes</b> (/web/**) — enriches with _meta, adds CORS</li>
 *   <li><b>Direct routes</b> (/api/**) — plain proxying with circuit breaker + rate limit</li>
 * </ol>
 *
 * <p>All routes share:
 * <ul>
 *   <li>RequestTransform filter: adds gateway headers, strips spoofable upstream headers</li>
 *   <li>JWT auth: enforced globally by {@link com.demo.gateway.filter.JwtAuthGlobalFilter} (order -100)</li>
 *   <li>Circuit breaker: Resilience4j via {@code circuitBreaker} filter name</li>
 *   <li>Rate limiting: Redis per-user via {@code RequestRateLimiter} filter</li>
 * </ul>
 */
@Configuration
public class RouteConfig {

    // ─── Mobile BFF routes ────────────────────────────────────────────────────

    @Bean
    public RouteLocator mobileRoutes(
            RouteLocatorBuilder builder,
            MobileResponseFilter mobileFilter,
            RequestTransformGatewayFilterFactory transformFactory) {

        return builder.routes()

            // Mobile → Accounts
            .route("mobile-accounts", r -> r
                .path("/mobile/accounts/**")
                .filters(f -> f
                    .rewritePath("/mobile/accounts/(?<segment>.*)", "/api/accounts/${segment}")
                    .filter(transformFactory.apply(new RequestTransformGatewayFilterFactory.Config()))
                    .filter(mobileFilter.apply(new MobileResponseFilter.Config()))
                    .requestRateLimiter(c -> c
                        .setRateLimiter(RateLimitConfig.MOBILE_RATE_LIMITER_REF)
                        .setKeyResolver(RateLimitConfig.USER_KEY_RESOLVER_REF))
                    .circuitBreaker(c -> c
                        .setName("accounts-cb")
                        .setFallbackUri("forward:/fallback/accounts")))
                .uri("lb://account-service"))

            // Mobile → Payments
            .route("mobile-payments", r -> r
                .path("/mobile/payments/**")
                .filters(f -> f
                    .rewritePath("/mobile/payments/(?<segment>.*)", "/api/payments/${segment}")
                    .filter(transformFactory.apply(new RequestTransformGatewayFilterFactory.Config()))
                    .filter(mobileFilter.apply(new MobileResponseFilter.Config()))
                    .requestRateLimiter(c -> c
                        .setRateLimiter(RateLimitConfig.MOBILE_RATE_LIMITER_REF)
                        .setKeyResolver(RateLimitConfig.USER_KEY_RESOLVER_REF))
                    .circuitBreaker(c -> c
                        .setName("payments-cb")
                        .setFallbackUri("forward:/fallback/payments")))
                .uri("lb://payment-service"))

            // Mobile → Users
            .route("mobile-users", r -> r
                .path("/mobile/users/**")
                .filters(f -> f
                    .rewritePath("/mobile/users/(?<segment>.*)", "/api/users/${segment}")
                    .filter(transformFactory.apply(new RequestTransformGatewayFilterFactory.Config()))
                    .filter(mobileFilter.apply(new MobileResponseFilter.Config()))
                    .requestRateLimiter(c -> c
                        .setRateLimiter(RateLimitConfig.MOBILE_RATE_LIMITER_REF)
                        .setKeyResolver(RateLimitConfig.USER_KEY_RESOLVER_REF))
                    .circuitBreaker(c -> c
                        .setName("users-cb")
                        .setFallbackUri("forward:/fallback/users")))
                .uri("lb://user-service"))

            .build();
    }

    // ─── Web BFF routes ───────────────────────────────────────────────────────

    @Bean
    public RouteLocator webRoutes(
            RouteLocatorBuilder builder,
            WebEnrichmentFilter webFilter,
            RequestTransformGatewayFilterFactory transformFactory) {

        return builder.routes()

            // Web → Accounts
            .route("web-accounts", r -> r
                .path("/web/accounts/**")
                .filters(f -> f
                    .rewritePath("/web/accounts/(?<segment>.*)", "/api/accounts/${segment}")
                    .filter(transformFactory.apply(new RequestTransformGatewayFilterFactory.Config()))
                    .filter(webFilter.apply(new WebEnrichmentFilter.Config()))
                    .requestRateLimiter(c -> c
                        .setRateLimiter(RateLimitConfig.WEB_RATE_LIMITER_REF)
                        .setKeyResolver(RateLimitConfig.USER_KEY_RESOLVER_REF))
                    .circuitBreaker(c -> c
                        .setName("accounts-cb")
                        .setFallbackUri("forward:/fallback/accounts")))
                .uri("lb://account-service"))

            // Web → Payments
            .route("web-payments", r -> r
                .path("/web/payments/**")
                .filters(f -> f
                    .rewritePath("/web/payments/(?<segment>.*)", "/api/payments/${segment}")
                    .filter(transformFactory.apply(new RequestTransformGatewayFilterFactory.Config()))
                    .filter(webFilter.apply(new WebEnrichmentFilter.Config()))
                    .requestRateLimiter(c -> c
                        .setRateLimiter(RateLimitConfig.WEB_RATE_LIMITER_REF)
                        .setKeyResolver(RateLimitConfig.USER_KEY_RESOLVER_REF))
                    .circuitBreaker(c -> c
                        .setName("payments-cb")
                        .setFallbackUri("forward:/fallback/payments")))
                .uri("lb://payment-service"))

            // Web → Users
            .route("web-users", r -> r
                .path("/web/users/**")
                .filters(f -> f
                    .rewritePath("/web/users/(?<segment>.*)", "/api/users/${segment}")
                    .filter(transformFactory.apply(new RequestTransformGatewayFilterFactory.Config()))
                    .filter(webFilter.apply(new WebEnrichmentFilter.Config()))
                    .requestRateLimiter(c -> c
                        .setRateLimiter(RateLimitConfig.WEB_RATE_LIMITER_REF)
                        .setKeyResolver(RateLimitConfig.USER_KEY_RESOLVER_REF))
                    .circuitBreaker(c -> c
                        .setName("users-cb")
                        .setFallbackUri("forward:/fallback/users")))
                .uri("lb://user-service"))

            .build();
    }

    // ─── Direct API routes ────────────────────────────────────────────────────

    @Bean
    public RouteLocator directRoutes(
            RouteLocatorBuilder builder,
            RequestTransformGatewayFilterFactory transformFactory) {

        return builder.routes()

            // Direct → Accounts (premium rate limit)
            .route("api-accounts", r -> r
                .path("/api/accounts/**")
                .filters(f -> f
                    .filter(transformFactory.apply(new RequestTransformGatewayFilterFactory.Config()))
                    .requestRateLimiter(c -> c
                        .setRateLimiter(RateLimitConfig.PREMIUM_RATE_LIMITER_REF)
                        .setKeyResolver(RateLimitConfig.USER_KEY_RESOLVER_REF))
                    .circuitBreaker(c -> c
                        .setName("accounts-cb")
                        .setFallbackUri("forward:/fallback/accounts")))
                .uri("lb://account-service"))

            // Direct → Payments
            .route("api-payments", r -> r
                .path("/api/payments/**")
                .filters(f -> f
                    .filter(transformFactory.apply(new RequestTransformGatewayFilterFactory.Config()))
                    .requestRateLimiter(c -> c
                        .setRateLimiter(RateLimitConfig.PREMIUM_RATE_LIMITER_REF)
                        .setKeyResolver(RateLimitConfig.USER_KEY_RESOLVER_REF))
                    .circuitBreaker(c -> c
                        .setName("payments-cb")
                        .setFallbackUri("forward:/fallback/payments")))
                .uri("lb://payment-service"))

            // Direct → Users
            .route("api-users", r -> r
                .path("/api/users/**")
                .filters(f -> f
                    .filter(transformFactory.apply(new RequestTransformGatewayFilterFactory.Config()))
                    .requestRateLimiter(c -> c
                        .setRateLimiter(RateLimitConfig.PREMIUM_RATE_LIMITER_REF)
                        .setKeyResolver(RateLimitConfig.USER_KEY_RESOLVER_REF))
                    .circuitBreaker(c -> c
                        .setName("users-cb")
                        .setFallbackUri("forward:/fallback/users")))
                .uri("lb://user-service"))

            .build();
    }
}
