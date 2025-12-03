package com.destore.finance.client;

import com.destore.finance.dto.EnablingRequest;
import com.destore.finance.dto.EnablingResponse;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * The resilience boundary around the external approval system.
 *
 * <p>This exists as its own bean on purpose: Resilience4j works through a Spring proxy,
 * so annotating a private method — or calling an annotated method from inside the same
 * bean — silently does nothing. Crossing a bean boundary is what makes the circuit
 * breaker and the retries real.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ExternalFinanceGateway {

    private static final String INSTANCE = "finance-approval-automation";

    private final ExternalFinanceClient client;

    @CircuitBreaker(name = INSTANCE, fallbackMethod = "declineOnFailure")
    @Retry(name = INSTANCE)
    public EnablingResponse approve(EnablingRequest request) {
        log.info("Calling Enabling system for request {}", request.getRequestId());
        return client.approveRequest(request);
    }

    /** No answer is never an approval. */
    private EnablingResponse declineOnFailure(EnablingRequest request, Throwable ex) {
        log.error("Enabling system unavailable for request {}: {}", request.getRequestId(), ex.getMessage());
        return EnablingResponse.builder()
                .requestId(request.getRequestId())
                .approved(false)
                .reason("External finance system unavailable: " + ex.getMessage())
                .build();
    }
}
