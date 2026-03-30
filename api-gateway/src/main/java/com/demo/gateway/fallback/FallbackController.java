package com.demo.gateway.fallback;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.time.Instant;
import java.util.Map;

/**
 * Circuit breaker fallback endpoints.
 *
 * <p>Each downstream service has a dedicated fallback that returns a meaningful
 * degraded response rather than a generic error. This is the "Graceful Degradation"
 * pattern — the gateway continues to serve requests even when a downstream is down.
 *
 * <p>Fallback responses include:
 * <ul>
 *   <li>Service-specific cached or default data where safe</li>
 *   <li>{@code X-Fallback: true} header so clients know they got degraded data</li>
 *   <li>RFC 9457 {@link ProblemDetail} on errors</li>
 * </ul>
 *
 * <p>Registered as circuit breaker fallback URIs in route config:
 * {@code forward:/fallback/accounts}, {@code forward:/fallback/payments}, etc.
 */
@RestController
@RequestMapping("/fallback")
@Slf4j
public class FallbackController {

    /**
     * Accounts service fallback.
     * Returns a degraded "no accounts available" response rather than 503.
     * Safe to cache: the client can display "data temporarily unavailable."
     */
    @GetMapping("/accounts")
    public Mono<Map<String, Object>> accountsFallback(ServerWebExchange exchange) {
        logFallback("account-service", exchange);
        exchange.getResponse().getHeaders().add("X-Fallback", "true");
        exchange.getResponse().getHeaders().add("X-Fallback-Service", "account-service");
        return Mono.just(Map.of(
            "accounts", java.util.List.of(),
            "message", "Account data is temporarily unavailable. Please try again shortly.",
            "fallback", true,
            "timestamp", Instant.now().toString()
        ));
    }

    /**
     * Payments service fallback.
     * Payment submission should NOT be silently dropped — return 503 with detail.
     */
    @GetMapping("/payments")
    public Mono<ProblemDetail> paymentsGetFallback(ServerWebExchange exchange) {
        logFallback("payment-service", exchange);
        exchange.getResponse().getHeaders().add("X-Fallback", "true");
        exchange.getResponse().setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
        ProblemDetail pd = ProblemDetail.forStatus(HttpStatus.SERVICE_UNAVAILABLE);
        pd.setTitle("Payment Service Unavailable");
        pd.setDetail("The payment service is temporarily unavailable. Your request was not processed. Please retry.");
        pd.setType(URI.create("https://api.example.com/errors/service-unavailable"));
        pd.setProperty("fallback", true);
        pd.setProperty("timestamp", Instant.now().toString());
        return Mono.just(pd);
    }

    @PostMapping("/payments")
    public Mono<ProblemDetail> paymentsPostFallback(ServerWebExchange exchange) {
        return paymentsGetFallback(exchange);
    }

    /**
     * Users service fallback.
     * Profile data can be served stale; preferences are non-critical.
     */
    @GetMapping("/users")
    public Mono<Map<String, Object>> usersFallback(ServerWebExchange exchange) {
        logFallback("user-service", exchange);
        exchange.getResponse().getHeaders().add("X-Fallback", "true");
        exchange.getResponse().getHeaders().add("X-Fallback-Service", "user-service");
        // Extract userId from the trusted header injected by JwtAuthGlobalFilter
        String userId = exchange.getRequest().getHeaders().getFirst("X-User-Id");
        return Mono.just(Map.of(
            "userId", userId != null ? userId : "unknown",
            "name", "Profile temporarily unavailable",
            "preferences", Map.of(),
            "message", "User profile data is temporarily unavailable.",
            "fallback", true,
            "timestamp", Instant.now().toString()
        ));
    }

    /**
     * Generic fallback for any unmatched path.
     */
    @GetMapping
    public Mono<ProblemDetail> genericFallback(ServerWebExchange exchange) {
        logFallback("unknown-service", exchange);
        exchange.getResponse().setStatusCode(HttpStatus.SERVICE_UNAVAILABLE);
        ProblemDetail pd = ProblemDetail.forStatus(HttpStatus.SERVICE_UNAVAILABLE);
        pd.setTitle("Service Temporarily Unavailable");
        pd.setDetail("The requested service is experiencing issues. Please try again later.");
        pd.setProperty("fallback", true);
        return Mono.just(pd);
    }

    private void logFallback(String service, ServerWebExchange exchange) {
        String correlationId = exchange.getRequest().getHeaders().getFirst("X-Correlation-Id");
        log.warn("[CIRCUIT_BREAKER] Fallback triggered for {} correlationId={} path={}",
            service, correlationId, exchange.getRequest().getPath());
    }
}
