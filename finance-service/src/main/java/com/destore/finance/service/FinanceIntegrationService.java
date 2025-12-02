package com.destore.finance.service;

import com.destore.exception.ResourceNotFoundException;
import com.destore.finance.client.ExternalFinanceGateway;
import com.destore.finance.dto.*;
import com.destore.finance.entity.FinanceRequest;
import com.destore.finance.entity.RequestStatus;
import com.destore.finance.repository.FinanceRequestRepository;
import com.destore.messaging.FinanceCommand;
import com.destore.messaging.FinanceEvent;
import com.destore.messaging.Topics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Owns the finance request lifecycle and the integration with the external
 * "Enabling" approval system. The external call is the one genuinely synchronous
 * hop in the system, which is why it sits behind a circuit breaker.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class FinanceIntegrationService {

    private final FinanceRequestRepository financeRequestRepository;
    private final ExternalFinanceGateway externalFinance;
    private final KafkaTemplate<String, Object> kafka;

    // ---------------------------------------------------------------- REST entry points

    /** Creates a request and evaluates it against the external system straight away. */
    @Transactional
    public FinanceApprovalResponse requestApproval(FinanceApprovalRequest request) {
        FinanceRequest financeRequest = financeRequestRepository.save(FinanceRequest.builder()
                .requestId(UUID.randomUUID().toString())
                .customerId(request.getCustomerId())
                .amount(request.getAmount())
                .status(RequestStatus.PENDING)
                .approvalNotes("Request submitted: " + request.getPurpose())
                .build());

        FinanceRequest evaluated = evaluate(financeRequest);

        return FinanceApprovalResponse.builder()
                .requestId(evaluated.getRequestId())
                .status(evaluated.getStatus())
                .approvedAmount(evaluated.getStatus() == RequestStatus.APPROVED ? evaluated.getAmount() : null)
                .message(evaluated.getApprovalNotes())
                .build();
    }

    /** Manual override by a finance officer. */
    @Transactional
    public FinanceApprovalResponse approveRequest(String requestId, String approvedBy, String notes) {
        FinanceRequest request = requirePending(requestId);

        request.setStatus(RequestStatus.APPROVED);
        request.setExternalReferenceId(requestId);
        request.setApprovalNotes("Manually approved by " + approvedBy + ". " + (notes == null ? "" : notes));
        financeRequestRepository.save(request);

        publishDecision(request, true, null);

        return FinanceApprovalResponse.builder()
                .requestId(requestId)
                .status(RequestStatus.APPROVED)
                .approvedAmount(request.getAmount())
                .message(request.getApprovalNotes())
                .build();
    }

    @Transactional
    public FinanceApprovalResponse declineRequest(String requestId, String declinedBy, String notes) {
        FinanceRequest request = requirePending(requestId);

        request.setStatus(RequestStatus.REJECTED);
        request.setApprovalNotes("Manually declined by " + declinedBy + ". "
                + (notes == null ? "No reason provided" : notes));
        financeRequestRepository.save(request);

        publishDecision(request, false, request.getApprovalNotes());

        return FinanceApprovalResponse.builder()
                .requestId(requestId)
                .status(RequestStatus.REJECTED)
                .message(request.getApprovalNotes())
                .build();
    }

    /** Re-runs anything left PENDING, typically after the external system was down. */
    @Transactional
    public int reprocessPendingRequests() {
        List<FinanceRequest> pending = financeRequestRepository.findByStatus(RequestStatus.PENDING);
        pending.forEach(this::evaluate);

        if (!pending.isEmpty()) {
            log.info("Reprocessed {} pending finance request(s)", pending.size());
        }
        return pending.size();
    }

    public FinanceRequest getFinanceRequest(String requestId) {
        return financeRequestRepository.findByRequestId(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("Finance request", requestId));
    }

    public List<FinanceRequest> getRequestsByCustomer(String customerId) {
        return financeRequestRepository.findByCustomerId(customerId);
    }

    public List<FinanceRequest> getRequestsByStatus(RequestStatus status) {
        return financeRequestRepository.findByStatus(status);
    }

    public List<FinanceRequest> getAllRequests() {
        return financeRequestRepository.findAll();
    }

    // ---------------------------------------------------------------- saga steps

    /** Saga step 3, for credit orders over the threshold. */
    @Transactional
    public void requestFinanceForOrder(FinanceCommand command) {
        FinanceRequest request = financeRequestRepository.save(FinanceRequest.builder()
                .requestId(UUID.randomUUID().toString())
                .orderId(command.getOrderId())
                .customerId(command.getCustomerId())
                .amount(command.getAmount())
                .status(RequestStatus.PENDING)
                .approvalNotes("Credit approval for order " + command.getOrderId())
                .build());

        FinanceRequest evaluated = evaluate(request);
        boolean approved = evaluated.getStatus() == RequestStatus.APPROVED;

        publish(FinanceEvent.builder()
                .type(approved ? FinanceEvent.Type.FINANCE_APPROVED : FinanceEvent.Type.FINANCE_REJECTED)
                .sagaId(command.getSagaId())
                .orderId(command.getOrderId())
                .customerId(command.getCustomerId())
                .requestId(evaluated.getRequestId())
                .amount(evaluated.getAmount())
                .reason(approved ? null : evaluated.getApprovalNotes())
                .occurredAt(LocalDateTime.now())
                .build());
    }

    /** Compensation for step 3. Always acknowledges so the saga can settle. */
    @Transactional
    public void cancelFinanceForOrder(FinanceCommand command) {
        Optional<FinanceRequest> found = financeRequestRepository.findByOrderId(command.getOrderId());
        String requestId = null;

        if (found.isPresent()) {
            FinanceRequest request = found.get();
            request.setStatus(RequestStatus.CANCELLED);
            request.setApprovalNotes("Cancelled by compensation for saga " + command.getSagaId());
            financeRequestRepository.save(request);
            requestId = request.getRequestId();
            log.info("Cancelled finance request {} for order {}", requestId, command.getOrderId());
        }

        publish(FinanceEvent.builder()
                .type(FinanceEvent.Type.FINANCE_CANCELLED)
                .sagaId(command.getSagaId())
                .orderId(command.getOrderId())
                .customerId(command.getCustomerId())
                .requestId(requestId)
                .amount(command.getAmount())
                .occurredAt(LocalDateTime.now())
                .build());
    }

    // ---------------------------------------------------------------- internals

    /**
     * One decision point for REST and saga traffic alike. A circuit-broken call returns
     * the fallback, which declines rather than approving on no answer.
     */
    private FinanceRequest evaluate(FinanceRequest request) {
        EnablingResponse response = externalFinance.approve(EnablingRequest.builder()
                .customerId(request.getCustomerId())
                .amount(request.getAmount())
                .requestId(request.getRequestId())
                .build());

        if (response.isApproved()) {
            request.setStatus(RequestStatus.APPROVED);
            request.setExternalReferenceId(response.getRequestId());
            request.setApprovalNotes("Approved by Enabling: " + response.getReason());
        } else {
            request.setStatus(RequestStatus.REJECTED);
            request.setApprovalNotes("Declined by Enabling: " + response.getReason());
        }

        log.info("Finance request {} {}", request.getRequestId(), request.getStatus());
        return financeRequestRepository.save(request);
    }

    private FinanceRequest requirePending(String requestId) {
        FinanceRequest request = getFinanceRequest(requestId);
        if (request.getStatus() != RequestStatus.PENDING) {
            throw new IllegalStateException("Request " + requestId + " is " + request.getStatus() + ", not PENDING");
        }
        return request;
    }

    private void publishDecision(FinanceRequest request, boolean approved, String reason) {
        publish(FinanceEvent.builder()
                .type(approved ? FinanceEvent.Type.FINANCE_APPROVED : FinanceEvent.Type.FINANCE_REJECTED)
                .orderId(request.getOrderId())
                .customerId(request.getCustomerId())
                .requestId(request.getRequestId())
                .amount(request.getAmount())
                .reason(reason)
                .occurredAt(LocalDateTime.now())
                .build());
    }

    private void publish(FinanceEvent event) {
        String key = event.getOrderId() != null ? event.getOrderId() : event.getRequestId();
        kafka.send(Topics.FINANCE_EVENTS, key, event);
    }
}
