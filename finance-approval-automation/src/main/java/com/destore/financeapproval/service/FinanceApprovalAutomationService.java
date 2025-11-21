package com.destore.financeapproval.service;

import com.destore.financeapproval.config.ConfigurationPersistence;
import com.destore.financeapproval.dto.ApprovalRequest;
import com.destore.financeapproval.dto.ApprovalResponse;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Properties;

/**
 * Stands in for the retailer's external "Enabling" finance system. Threshold, latency
 * and whether automatic decisions happen at all are tunable at runtime through
 * /api/finance-approval/config, which is what makes the circuit breaker in
 * finance-service demonstrable: push the delay past the timeout and watch it trip.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FinanceApprovalAutomationService {

    private final ConfigurationPersistence configurationPersistence;

    @Value("${enabling.approval.threshold:50000.00}")
    private BigDecimal configuredThreshold;

    @Value("${enabling.approval.processing-delay-ms:500}")
    private long configuredDelayMs;

    @Value("${enabling.approval.auto-approve-enabled:true}")
    private boolean configuredAutoApprove;

    private volatile BigDecimal approvalThreshold;
    private volatile long processingDelayMs;
    private volatile boolean autoApproveEnabled;

    /** Runtime overrides outlive a restart. */
    @PostConstruct
    void loadPersistedConfiguration() {
        approvalThreshold = configuredThreshold;
        processingDelayMs = configuredDelayMs;
        autoApproveEnabled = configuredAutoApprove;

        Properties saved = configurationPersistence.loadConfiguration();
        if (saved.containsKey("approvalThreshold")) {
            approvalThreshold = new BigDecimal(saved.getProperty("approvalThreshold"));
        }
        if (saved.containsKey("processingDelayMs")) {
            processingDelayMs = Long.parseLong(saved.getProperty("processingDelayMs"));
        }
        if (saved.containsKey("autoApproveEnabled")) {
            autoApproveEnabled = Boolean.parseBoolean(saved.getProperty("autoApproveEnabled"));
        }

        log.info("Enabling simulator ready: threshold={}, delay={}ms, autoApprove={}",
                approvalThreshold, processingDelayMs, autoApproveEnabled);
    }

    public ApprovalResponse processApproval(ApprovalRequest request) {
        log.info("Evaluating request {} for customer {} at {}",
                request.getRequestId(), request.getCustomerId(), request.getAmount());

        simulateProcessingTime();

        if (!autoApproveEnabled) {
            return response(request, false, "Automatic approval is disabled; manual review required");
        }

        boolean approved = request.getAmount().compareTo(approvalThreshold) < 0;
        String reason = approved
                ? "Approved - amount within limit of £%.2f".formatted(approvalThreshold)
                : "Rejected - amount exceeds limit of £%.2f".formatted(approvalThreshold);

        return response(request, approved, reason);
    }

    private ApprovalResponse response(ApprovalRequest request, boolean approved, String reason) {
        log.info("Decision for {}: {} ({})", request.getRequestId(), approved ? "APPROVED" : "REJECTED", reason);
        return ApprovalResponse.builder()
                .requestId(request.getRequestId())
                .approved(approved)
                .approvedAmount(approved ? request.getAmount() : BigDecimal.ZERO)
                .reason(reason)
                .build();
    }

    private void simulateProcessingTime() {
        if (processingDelayMs <= 0) {
            return;
        }
        try {
            Thread.sleep(processingDelayMs);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    public BigDecimal getApprovalThreshold() {
        return approvalThreshold;
    }

    public void setApprovalThreshold(BigDecimal approvalThreshold) {
        this.approvalThreshold = approvalThreshold;
        persist();
    }

    public long getProcessingDelayMs() {
        return processingDelayMs;
    }

    public void setProcessingDelayMs(long processingDelayMs) {
        this.processingDelayMs = processingDelayMs;
        persist();
    }

    public boolean isAutoApproveEnabled() {
        return autoApproveEnabled;
    }

    public void setAutoApproveEnabled(boolean autoApproveEnabled) {
        this.autoApproveEnabled = autoApproveEnabled;
        persist();
    }

    /** Explicit save, used by the config endpoint after a batch of updates. */
    public void persistConfiguration() {
        configurationPersistence.saveConfiguration(approvalThreshold, processingDelayMs, autoApproveEnabled);
    }

    private void persist() {
        persistConfiguration();
    }
}
