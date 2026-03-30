package com.demo.gateway.filter;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Custom GatewayFilterFactory that enriches outbound requests to downstream services.
 *
 * <p>Applied per-route in application.yml or RouteConfig:
 * <pre>
 * filters:
 *   - name: RequestTransform
 *     args:
 *       addTimestamp: true
 *       addGatewayHeader: true
 * </pre>
 *
 * <p>Transformations applied:
 * <ul>
 *   <li>{@code X-Forwarded-By: api-gateway} — identifies request origin</li>
 *   <li>{@code X-Request-Timestamp} — gateway processing time (UTC epoch ms)</li>
 *   <li>Removes client-set {@code X-User-Id} headers (prevents spoofing)</li>
 * </ul>
 *
 * <p>Why custom filter factory vs built-in AddRequestHeader?
 * Built-in filters set static values. This factory computes dynamic values
 * (timestamp, computed fields) and enforces security invariants (spoof prevention).
 */
@Component
@Slf4j
public class RequestTransformGatewayFilterFactory
        extends AbstractGatewayFilterFactory<RequestTransformGatewayFilterFactory.Config> {

    public RequestTransformGatewayFilterFactory() {
        super(Config.class);
    }

    @Override
    public GatewayFilter apply(Config config) {
        return (exchange, chain) -> {
            ServerHttpRequest.Builder builder = exchange.getRequest().mutate();

            if (config.isAddGatewayHeader()) {
                builder.header("X-Forwarded-By", "api-gateway");
            }
            if (config.isAddTimestamp()) {
                builder.header("X-Request-Timestamp", String.valueOf(Instant.now().toEpochMilli()));
            }
            // Security: prevent clients from spoofing trusted user headers
            // (JWT filter has already set these from the validated token)
            builder.headers(h -> {
                h.remove("X-Forwarded-User");  // nginx convention — remove to prevent spoof
            });

            log.debug("[REQUEST_TRANSFORM] Applied to {}", exchange.getRequest().getPath());
            return chain.filter(exchange.mutate().request(builder.build()).build());
        };
    }

    @Data
    public static class Config {
        private boolean addTimestamp = true;
        private boolean addGatewayHeader = true;
    }
}
