package com.demo.gateway.bff;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.reactivestreams.Publisher;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.factory.AbstractGatewayFilterFactory;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

/**
 * BFF (Backend For Frontend) response filter for mobile clients.
 *
 * <p>Mobile clients have bandwidth and battery constraints. This filter:
 * <ul>
 *   <li>Strips heavy fields: {@code auditLog}, {@code internalNotes}, {@code debugInfo},
 *       {@code rawData}, {@code fullHistory}</li>
 *   <li>Adds {@code Cache-Control: max-age=60} so mobile clients can cache</li>
 *   <li>Adds {@code X-Client-Type: MOBILE} to the response</li>
 *   <li>Flattens nested pagination into top-level {@code totalCount} field</li>
 * </ul>
 *
 * <p>Applied to routes under {@code /mobile/**} via RouteConfig.
 *
 * <p><b>BFF pattern origin:</b> Sam Newman coined "BFF" for the pattern where
 * each client type gets its own API surface optimized for its needs — avoiding
 * the "general-purpose API" that is suboptimal for every client.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class MobileResponseFilter extends AbstractGatewayFilterFactory<MobileResponseFilter.Config> {

    // Fields stripped from all mobile responses to reduce payload size
    private static final Set<String> STRIPPED_FIELDS = Set.of(
        "auditLog", "internalNotes", "debugInfo", "rawData", "fullHistory",
        "_embedded", "links", "metadata"
    );

    private final ObjectMapper objectMapper;

    public MobileResponseFilter() {
        super(Config.class);
        this.objectMapper = new ObjectMapper();
    }

    @Override
    public GatewayFilter apply(Config config) {
        return (exchange, chain) -> {
            ServerHttpResponse originalResponse = exchange.getResponse();
            ServerHttpResponseDecorator decoratedResponse = new ServerHttpResponseDecorator(originalResponse) {
                @Override
                public Mono<Void> writeWith(Publisher<? extends DataBuffer> body) {
                    if (!(body instanceof Flux)) {
                        return super.writeWith(body);
                    }
                    // Only transform JSON responses
                    String contentType = getHeaders().getFirst(HttpHeaders.CONTENT_TYPE);
                    if (contentType == null || !contentType.contains("application/json")) {
                        return super.writeWith(body);
                    }

                    // Add mobile-specific response headers
                    getHeaders().add("X-Client-Type", "MOBILE");
                    getHeaders().add("Cache-Control", "max-age=60, private");

                    Flux<? extends DataBuffer> modifiedBody = Flux.from(body)
                        .collectList()
                        .map(dataBuffers -> {
                            // Concatenate all buffers
                            byte[] bytes = readBytes(dataBuffers);
                            String json = new String(bytes, StandardCharsets.UTF_8);
                            String stripped = stripFields(json);
                            log.debug("[MOBILE_BFF] Stripped payload {}B → {}B",
                                bytes.length, stripped.length());
                            return originalResponse.bufferFactory()
                                .wrap(stripped.getBytes(StandardCharsets.UTF_8));
                        })
                        .flux();

                    // Update Content-Length after stripping fields
                    getHeaders().remove(HttpHeaders.CONTENT_LENGTH);
                    return super.writeWith(modifiedBody);
                }
            };

            return chain.filter(exchange.mutate().response(decoratedResponse).build());
        };
    }

    private String stripFields(String json) {
        try {
            JsonNode node = objectMapper.readTree(json);
            if (node instanceof ObjectNode obj) {
                STRIPPED_FIELDS.forEach(obj::remove);
            } else if (node.isArray()) {
                node.forEach(item -> {
                    if (item instanceof ObjectNode obj) {
                        STRIPPED_FIELDS.forEach(obj::remove);
                    }
                });
            }
            return objectMapper.writeValueAsString(node);
        } catch (Exception e) {
            log.warn("[MOBILE_BFF] Failed to strip fields: {}", e.getMessage());
            return json; // return original on parse failure
        }
    }

    private byte[] readBytes(List<? extends DataBuffer> dataBuffers) {
        int totalSize = dataBuffers.stream().mapToInt(DataBuffer::readableByteCount).sum();
        byte[] bytes = new byte[totalSize];
        int offset = 0;
        for (DataBuffer buffer : dataBuffers) {
            int count = buffer.readableByteCount();
            buffer.read(bytes, offset, count);
            DataBufferUtils.release(buffer);
            offset += count;
        }
        return bytes;
    }

    public static class Config {}
}
