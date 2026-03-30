package com.demo.gateway.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.event.RefreshRoutesEvent;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.route.RouteDefinitionRepository;
import org.springframework.cloud.gateway.route.RouteDefinitionWriter;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Dynamic route management — add, remove, and list routes at runtime without restart.
 *
 * <p>This is one of the most powerful Spring Cloud Gateway features for ops teams:
 * <ul>
 *   <li>Add a new backend service route without redeployment</li>
 *   <li>Remove a route for maintenance without stopping the gateway</li>
 *   <li>A/B test by temporarily routing a path to a canary service</li>
 * </ul>
 *
 * <p>Routes are stored in-memory by default (lost on restart).
 * For persistence, swap the {@link RouteDefinitionRepository} bean for a Redis or
 * database-backed implementation.
 *
 * <p>After any mutation, {@link RefreshRoutesEvent} is published to trigger
 * hot-reload of the route predicate and filter chains.
 *
 * <p><b>Demo endpoints:</b>
 * <pre>
 * GET  /admin/routes                    — list all routes
 * POST /admin/routes                    — add a route (RouteDefinition JSON body)
 * DELETE /admin/routes/{routeId}        — remove a route by ID
 * </pre>
 *
 * <p><b>Example POST body:</b>
 * <pre>{@code
 * {
 *   "id": "canary-accounts",
 *   "uri": "http://account-service-v2:8080",
 *   "predicates": [{"name": "Path", "args": {"pattern": "/canary/accounts/**"}}],
 *   "filters": [{"name": "RewritePath",
 *                "args": {"regexp": "/canary/accounts/(?<segment>.*)",
 *                         "replacement": "/api/accounts/${segment}"}}]
 * }
 * }</pre>
 */
@RestController
@RequestMapping("/admin/routes")
@RequiredArgsConstructor
@Slf4j
public class DynamicRouteController {

    private final RouteDefinitionWriter routeDefinitionWriter;
    private final RouteDefinitionRepository routeDefinitionRepository;
    private final ApplicationEventPublisher publisher;

    /**
     * List all currently active route definitions.
     */
    @GetMapping
    public Flux<RouteDefinition> listRoutes() {
        return routeDefinitionRepository.getRouteDefinitions();
    }

    /**
     * Add a new route at runtime.
     *
     * <p>After saving, publishes {@link RefreshRoutesEvent} to hot-reload the route table.
     * The new route is active within milliseconds.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<Void> addRoute(@RequestBody RouteDefinition routeDefinition) {
        log.info("[DYNAMIC_ROUTE] Adding route id={} uri={}", routeDefinition.getId(), routeDefinition.getUri());
        return routeDefinitionWriter.save(Mono.just(routeDefinition))
            .doOnSuccess(v -> {
                publisher.publishEvent(new RefreshRoutesEvent(this));
                log.info("[DYNAMIC_ROUTE] Route added and routes refreshed: {}", routeDefinition.getId());
            });
    }

    /**
     * Delete a route by ID.
     *
     * <p>If the route does not exist, returns 404.
     */
    @DeleteMapping("/{routeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deleteRoute(@PathVariable String routeId) {
        log.info("[DYNAMIC_ROUTE] Removing route id={}", routeId);
        return routeDefinitionWriter.delete(Mono.just(routeId))
            .doOnSuccess(v -> {
                publisher.publishEvent(new RefreshRoutesEvent(this));
                log.info("[DYNAMIC_ROUTE] Route removed and routes refreshed: {}", routeId);
            })
            .onErrorResume(ex -> {
                log.warn("[DYNAMIC_ROUTE] Route not found: {}", routeId);
                return Mono.error(new RouteNotFoundException(routeId));
            });
    }

    // ─── Exception ────────────────────────────────────────────────────────────

    @ResponseStatus(HttpStatus.NOT_FOUND)
    public static class RouteNotFoundException extends RuntimeException {
        public RouteNotFoundException(String routeId) {
            super("Route not found: " + routeId);
        }
    }
}
