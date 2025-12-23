package com.destore.gateway.config;

import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.timelimiter.TimeLimiterConfig;
import org.springframework.cloud.circuitbreaker.resilience4j.ReactiveResilience4JCircuitBreakerFactory;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JConfigBuilder;
import org.springframework.cloud.client.circuitbreaker.Customizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * Circuit breaker defaults for every downstream route.
 *
 * <p>Configured in code rather than in application.yml on purpose: the gateway pulls in
 * spring-cloud-starter-circuitbreaker-reactor-resilience4j, not the Resilience4j Spring
 * Boot starter, so <code>resilience4j.*</code> properties are never bound and the
 * defaults quietly apply instead — including a one-second time limiter that trips the
 * breaker on nothing worse than a cold JVM.
 */
@Configuration
public class ResilienceConfig {

    @Bean
    public Customizer<ReactiveResilience4JCircuitBreakerFactory> downstreamDefaults() {
        return factory -> factory.configureDefault(id -> new Resilience4JConfigBuilder(id)
                .circuitBreakerConfig(CircuitBreakerConfig.custom()
                        // A ten-call window makes every single blip 10% of the record and
                        // trips a route on three consecutive failures, which is why the
                        // console showed the same figures on every row: each breaker was
                        // saturated by the first ten reads. Measure the rate over real
                        // traffic, but start evaluating it well before the window fills.
                        .slidingWindowSize(100)
                        .minimumNumberOfCalls(20)
                        .failureRateThreshold(50)
                        .waitDurationInOpenState(Duration.ofSeconds(30))
                        .permittedNumberOfCallsInHalfOpenState(3)
                        .automaticTransitionFromOpenToHalfOpenEnabled(true)
                        .build())
                .timeLimiterConfig(TimeLimiterConfig.custom()
                        .timeoutDuration(Duration.ofSeconds(30))
                        .build())
                .build());
    }
}
