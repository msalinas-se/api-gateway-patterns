package com.demo.gateway.filter;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Global filter that adds response timing headers.
 *
 * <p>Adds {@code X-Response-Time-Ms} and {@code X-Gateway-Version} to every response.
 * Useful for SLA monitoring and debugging latency.
 *
 * <p>Order {@code Integer.MAX_VALUE - 1} — runs last so it captures total gateway time
 * including all route-level filters and the upstream call.
 */
@Component
@Slf4j
public class ResponseTimingGlobalFilter implements GlobalFilter, Ordered {

    private static final String START_TIME_ATTR = "requestStartTime";
    private static final String GATEWAY_VERSION = "1.0.0";

    @Override
    public int getOrder() { return Integer.MAX_VALUE - 1; }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        exchange.getAttributes().put(START_TIME_ATTR, System.currentTimeMillis());

        return chain.filter(exchange).then(Mono.fromRunnable(() -> {
            Long startTime = exchange.getAttribute(START_TIME_ATTR);
            if (startTime != null) {
                long elapsed = System.currentTimeMillis() - startTime;
                ServerHttpResponse response = exchange.getResponse();
                if (!response.isCommitted()) {
                    response.getHeaders().add("X-Response-Time-Ms", String.valueOf(elapsed));
                    response.getHeaders().add("X-Gateway-Version", GATEWAY_VERSION);
                }
                log.info("[TIMING] {} {} → {} {}ms",
                    exchange.getRequest().getMethod(),
                    exchange.getRequest().getPath(),
                    response.getStatusCode(),
                    elapsed);
            }
        }));
    }
}
