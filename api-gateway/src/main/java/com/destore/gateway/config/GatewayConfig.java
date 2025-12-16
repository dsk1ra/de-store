package com.destore.gateway.config;

import com.destore.gateway.filter.JwtAuthenticationFilter;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Single entry point for REST traffic. Order placement used to be orchestrated here;
 * it now belongs to the order service's saga, so the gateway is back to what a gateway
 * should be — routing and authentication.
 */
@Configuration
@RequiredArgsConstructor
public class GatewayConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    @Value("${services.auth:http://auth-service:8081}")
    private String authService;

    @Value("${services.pricing:http://pricing-service:8082}")
    private String pricingService;

    @Value("${services.inventory:http://inventory-service:8083}")
    private String inventoryService;

    @Value("${services.finance:http://finance-service:8084}")
    private String financeService;

    @Value("${services.notification:http://notification-service:8085}")
    private String notificationService;

    @Value("${services.order:http://order-service:8086}")
    private String orderService;

    @Value("${services.fulfilment:http://fulfilment-service:8087}")
    private String fulfilmentService;

    @Value("${services.client:http://client-service:8088}")
    private String clientService;

    @Value("${services.analytics:http://analytics-service:8089}")
    private String analyticsService;

    @Value("${services.enabling:http://finance-approval-automation:9000}")
    private String enablingService;

    @Value("${services.graph:http://apollo-router:4000}")
    private String federatedGraph;

    @Bean
    public RouteLocator customRouteLocator(RouteLocatorBuilder builder) {
        return builder.routes()
                // login issues the token, so it cannot require one
                .route("auth-service", r -> r.path("/auth/**").uri(authService))

                .route("pricing-service", r -> r.path("/api/pricing/**").filters(f -> f.filter(jwt())
                        .circuitBreaker(cb -> cb.setName("pricing-service").setFallbackUri("forward:/fallback"))).uri(pricingService))
                .route("inventory-service", r -> r.path("/api/inventory/**").filters(f -> f.filter(jwt())
                        .circuitBreaker(cb -> cb.setName("inventory-service").setFallbackUri("forward:/fallback"))).uri(inventoryService))
                .route("finance-service", r -> r.path("/api/finance/**").filters(f -> f.filter(jwt())
                        .circuitBreaker(cb -> cb.setName("finance-service").setFallbackUri("forward:/fallback"))).uri(financeService))
                .route("notification-service", r -> r.path("/api/notifications/**").filters(f -> f.filter(jwt())
                        .circuitBreaker(cb -> cb.setName("notification-service").setFallbackUri("forward:/fallback"))).uri(notificationService))
                .route("order-service", r -> r.path("/api/orders/**").filters(f -> f.filter(jwt())
                        .circuitBreaker(cb -> cb.setName("order-service").setFallbackUri("forward:/fallback"))).uri(orderService))
                .route("fulfilment-service", r -> r.path("/api/fulfilment/**").filters(f -> f.filter(jwt())
                        .circuitBreaker(cb -> cb.setName("fulfilment-service").setFallbackUri("forward:/fallback"))).uri(fulfilmentService))
                .route("client-service", r -> r.path("/api/clients/**").filters(f -> f.filter(jwt())
                        .circuitBreaker(cb -> cb.setName("client-service").setFallbackUri("forward:/fallback"))).uri(clientService))
                .route("analytics-service", r -> r.path("/api/analytics/**").filters(f -> f.filter(jwt())
                        .circuitBreaker(cb -> cb.setName("analytics-service").setFallbackUri("forward:/fallback"))).uri(analyticsService))

                // the federated graph behind the same door as REST
                .route("federated-graph", r -> r.path("/graphql/**").filters(f -> f.filter(jwt())
                        .circuitBreaker(cb -> cb.setName("federated-graph").setFallbackUri("forward:/fallback"))).uri(federatedGraph))

                // the Enabling simulator stands in for an external system, outside our auth
                .route("enabling-simulator", r -> r.path("/api/finance-approval/**").uri(enablingService))

                .build();
    }

    private GatewayFilter jwt() {
        return jwtAuthenticationFilter.apply(new JwtAuthenticationFilter.Config());
    }
}
