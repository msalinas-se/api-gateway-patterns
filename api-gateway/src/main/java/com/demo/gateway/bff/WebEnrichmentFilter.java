package com.demo.gateway.bff;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.demo.gateway.filter.CorrelationIdGlobalFilter;
import lombok.extern.slf4j.Slf4j;
import org.reactivestreams.Publisher;
import org.springframework.cloud.gateway.filter.GatewayFilter;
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
import java.time.Instant;
import java.util.List;

/**
 * BFF response enrichment filter for web clients.
 *
 * <p>Web clients (React SPA) need richer metadata for pagination, HATEOAS links,
 * and developer tooling. This filter adds:
 * <ul>
 *   <li>{@code _meta.correlationId} — matches the request's X-Correlation-Id</li>
 *   <li>{@code _meta.timestamp} — server response timestamp</li>
 *   <li>{@code _meta.version} — API version from route config</li>
 *   <li>{@code X-Client-Type: WEB} response header</li>
 *   <li>CORS headers for the SPA origin</li>
 * </ul>
 *
 * <p>Applied to routes under {@code /web/**} via RouteConfig.
 */
@Component
@Slf4j
public class WebEnrichmentFilter extends AbstractGatewayFilterFactory<WebEnrichmentFilter.Config> {

    private final ObjectMapper objectMapper = new ObjectMapper();

    public WebEnrichmentFilter() {
        super(Config.class);
    }

    @Override
    public GatewayFilter apply(Config config) {
        return (exchange, chain) -> {
            ServerHttpResponse originalResponse = exchange.getResponse();
            String correlationId = exchange.getRequest().getHeaders()
                .getFirst(CorrelationIdGlobalFilter.CORRELATION_ID_HEADER);

            ServerHttpResponseDecorator decorated = new ServerHttpResponseDecorator(originalResponse) {
                @Override
                public Mono<Void> writeWith(Publisher<? extends DataBuffer> body) {
                    if (!(body instanceof Flux)) return super.writeWith(body);
                    String ct = getHeaders().getFirst(HttpHeaders.CONTENT_TYPE);
                    if (ct == null || !ct.contains("application/json")) return super.writeWith(body);

                    getHeaders().add("X-Client-Type", "WEB");
                    getHeaders().add("Access-Control-Allow-Origin", config.getCorsOrigin());
                    getHeaders().add("Vary", "Origin");

                    Flux<? extends DataBuffer> enriched = Flux.from(body)
                        .collectList()
                        .map(buffers -> {
                            byte[] bytes = readBytes(buffers);
                            String json = new String(bytes, StandardCharsets.UTF_8);
                            String result = enrich(json, correlationId, config.getApiVersion());
                            getHeaders().remove(HttpHeaders.CONTENT_LENGTH);
                            return originalResponse.bufferFactory()
                                .wrap(result.getBytes(StandardCharsets.UTF_8));
                        })
                        .flux();

                    return super.writeWith(enriched);
                }
            };

            return chain.filter(exchange.mutate().response(decorated).build());
        };
    }

    private String enrich(String json, String correlationId, String version) {
        try {
            JsonNode node = objectMapper.readTree(json);
            if (node instanceof ObjectNode obj) {
                ObjectNode meta = objectMapper.createObjectNode();
                meta.put("timestamp", Instant.now().toString());
                meta.put("version", version != null ? version : "v1");
                if (correlationId != null) meta.put("correlationId", correlationId);
                obj.set("_meta", meta);
            }
            return objectMapper.writeValueAsString(node);
        } catch (Exception e) {
            log.warn("[WEB_BFF] Enrichment failed: {}", e.getMessage());
            return json;
        }
    }

    private byte[] readBytes(List<? extends DataBuffer> buffers) {
        int total = buffers.stream().mapToInt(DataBuffer::readableByteCount).sum();
        byte[] bytes = new byte[total];
        int offset = 0;
        for (DataBuffer b : buffers) {
            int count = b.readableByteCount();
            b.read(bytes, offset, count);
            DataBufferUtils.release(b);
            offset += count;
        }
        return bytes;
    }

    @lombok.Data
    public static class Config {
        private String corsOrigin = "*";
        private String apiVersion = "v1";
    }
}
