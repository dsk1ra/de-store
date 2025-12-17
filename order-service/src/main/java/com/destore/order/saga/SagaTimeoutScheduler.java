package com.destore.order.saga;

import com.destore.order.entity.SagaInstance;
import com.destore.order.entity.SagaStatus;
import com.destore.order.repository.SagaInstanceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * A service that never replies would otherwise leave an order stuck in PENDING with
 * stock reserved forever. Sagas that sit on one step past the timeout are compensated.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SagaTimeoutScheduler {

    private final SagaInstanceRepository sagaRepository;
    private final SagaOrchestrator orchestrator;

    @Value("${saga.step-timeout-seconds:30}")
    private long stepTimeoutSeconds;

    @Scheduled(fixedDelayString = "${saga.timeout-sweep-ms:10000}")
    @Transactional
    public void sweepStalledSagas() {
        LocalDateTime cutoff = LocalDateTime.now().minusSeconds(stepTimeoutSeconds);
        List<SagaInstance> stalled = sagaRepository.findByStatusAndLastStepAtBefore(SagaStatus.RUNNING, cutoff);

        for (SagaInstance saga : stalled) {
            log.warn("Saga {} stalled on {} for over {}s", saga.getSagaId(), saga.getCurrentStep(), stepTimeoutSeconds);
            orchestrator.compensate(saga, "step " + saga.getCurrentStep() + " timed out after " + stepTimeoutSeconds + "s");
        }
    }
}
