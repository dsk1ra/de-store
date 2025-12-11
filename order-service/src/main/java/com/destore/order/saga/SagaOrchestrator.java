package com.destore.order.saga;

import com.destore.messaging.*;
import com.destore.order.entity.*;
import com.destore.order.repository.OrderRepository;
import com.destore.order.repository.SagaInstanceRepository;
import com.destore.order.repository.SagaStepRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Orchestration-based saga for PLACE_ORDER.
 *
 * <p>Forward path: quote price, reserve stock, finance approval (credit orders only),
 * confirm stock, award loyalty points, create shipment. Every step is a command on the
 * owning service's command topic and a reply on its event topic — the orchestrator never
 * calls a service synchronously, so a service being down delays the saga instead of
 * failing it.
 *
 * <p>Failure at any step puts the saga into COMPENSATING and issues the compensating
 * command for every step already completed, in reverse order. The saga only reaches a
 * terminal state once every compensation has been acknowledged.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SagaOrchestrator {

    private final SagaInstanceRepository sagaRepository;
    private final SagaStepRepository stepRepository;
    private final OrderRepository orderRepository;
    private final SagaCommandSender sender;

    @Value("${saga.finance-threshold:1000}")
    private BigDecimal financeThreshold;

    // ---------------------------------------------------------------- forward path

    /** Kicks off a freshly persisted saga by asking pricing for a quote. */
    @Transactional
    public void start(SagaInstance saga, List<OrderLine> lines) {
        recordStep(saga, SagaStep.QUOTE_PRICE, StepStatus.STARTED, null);
        sender.quotePrice(saga, lines);
        log.info("Saga {} started for order {}", saga.getSagaId(), saga.getOrderId());
    }

    @KafkaListener(topics = Topics.PRICING_EVENTS, groupId = "order-saga",
            properties = {"spring.json.value.default.type=com.destore.messaging.PricingEvent"})
    @Transactional
    public void onPricingEvent(PricingEvent event) {
        SagaInstance saga = lockRunning(event.getSagaId(), SagaStep.QUOTE_PRICE);
        if (saga == null) {
            return;
        }

        if (event.getType() != PricingEvent.Type.PRICE_QUOTED) {
            failStep(saga, SagaStep.QUOTE_PRICE, event.getReason());
            return;
        }

        CustomerOrder order = orderRepository.findById(saga.getOrderId()).orElseThrow();
        applyQuoteToOrder(order, event);
        orderRepository.save(order);

        saga.setTotal(event.getTotal());
        completeStep(saga, SagaStep.QUOTE_PRICE, "total=" + event.getTotal());
        advance(saga, SagaStep.RESERVE_STOCK, order);
    }

    @KafkaListener(topics = Topics.INVENTORY_EVENTS, groupId = "order-saga",
            properties = {"spring.json.value.default.type=com.destore.messaging.InventoryEvent"})
    @Transactional
    public void onInventoryEvent(InventoryEvent event) {
        if (event.getSagaId() == null) {
            return; // low-stock broadcasts carry no saga
        }

        switch (event.getType()) {
            case STOCK_RESERVED -> {
                SagaInstance saga = lockRunning(event.getSagaId(), SagaStep.RESERVE_STOCK);
                if (saga == null) {
                    return;
                }
                completeStep(saga, SagaStep.RESERVE_STOCK, String.join(",", safe(event.getReservationIds())));
                CustomerOrder order = orderRepository.findById(saga.getOrderId()).orElseThrow();
                advance(saga, nextAfterReserve(saga), order);
            }
            case STOCK_RESERVATION_FAILED -> {
                SagaInstance saga = lockRunning(event.getSagaId(), SagaStep.RESERVE_STOCK);
                if (saga == null) {
                    return;
                }
                failStep(saga, SagaStep.RESERVE_STOCK, event.getReason());
            }
            case STOCK_CONFIRMED -> {
                SagaInstance saga = lockRunning(event.getSagaId(), SagaStep.CONFIRM_STOCK);
                if (saga == null) {
                    return;
                }
                completeStep(saga, SagaStep.CONFIRM_STOCK, null);
                CustomerOrder order = orderRepository.findById(saga.getOrderId()).orElseThrow();
                advance(saga, SagaStep.AWARD_POINTS, order);
            }
            case STOCK_RELEASED -> acknowledgeCompensation(event.getSagaId(), SagaStep.RESERVE_STOCK);
            default -> {
                // LOW_STOCK is a broadcast for notification/analytics, not a saga reply
            }
        }
    }

    @KafkaListener(topics = Topics.FINANCE_EVENTS, groupId = "order-saga",
            properties = {"spring.json.value.default.type=com.destore.messaging.FinanceEvent"})
    @Transactional
    public void onFinanceEvent(FinanceEvent event) {
        if (event.getSagaId() == null) {
            return;
        }

        switch (event.getType()) {
            case FINANCE_APPROVED -> {
                SagaInstance saga = lockRunning(event.getSagaId(), SagaStep.FINANCE_APPROVAL);
                if (saga == null) {
                    return;
                }
                completeStep(saga, SagaStep.FINANCE_APPROVAL, "requestId=" + event.getRequestId());
                CustomerOrder order = orderRepository.findById(saga.getOrderId()).orElseThrow();
                advance(saga, SagaStep.CONFIRM_STOCK, order);
            }
            case FINANCE_REJECTED -> {
                SagaInstance saga = lockRunning(event.getSagaId(), SagaStep.FINANCE_APPROVAL);
                if (saga == null) {
                    return;
                }
                failStep(saga, SagaStep.FINANCE_APPROVAL, event.getReason());
            }
            case FINANCE_CANCELLED -> acknowledgeCompensation(event.getSagaId(), SagaStep.FINANCE_APPROVAL);
        }
    }

    @KafkaListener(topics = Topics.CLIENT_EVENTS, groupId = "order-saga",
            properties = {"spring.json.value.default.type=com.destore.messaging.ClientEvent"})
    @Transactional
    public void onClientEvent(ClientEvent event) {
        if (event.getSagaId() == null) {
            return;
        }

        switch (event.getType()) {
            case POINTS_AWARDED -> {
                SagaInstance saga = lockRunning(event.getSagaId(), SagaStep.AWARD_POINTS);
                if (saga == null) {
                    return;
                }
                completeStep(saga, SagaStep.AWARD_POINTS, "points=" + event.getPoints());
                CustomerOrder order = orderRepository.findById(saga.getOrderId()).orElseThrow();
                advance(saga, SagaStep.CREATE_SHIPMENT, order);
            }
            case POINTS_FAILED -> {
                SagaInstance saga = lockRunning(event.getSagaId(), SagaStep.AWARD_POINTS);
                if (saga == null) {
                    return;
                }
                failStep(saga, SagaStep.AWARD_POINTS, event.getReason());
            }
            case POINTS_REVERSED -> acknowledgeCompensation(event.getSagaId(), SagaStep.AWARD_POINTS);
            default -> {
                // TIER_CHANGED is informational
            }
        }
    }

    @KafkaListener(topics = Topics.FULFILMENT_EVENTS, groupId = "order-saga",
            properties = {"spring.json.value.default.type=com.destore.messaging.FulfilmentEvent"})
    @Transactional
    public void onFulfilmentEvent(FulfilmentEvent event) {
        if (event.getSagaId() == null) {
            return;
        }

        switch (event.getType()) {
            case SHIPMENT_CREATED -> {
                SagaInstance saga = lockRunning(event.getSagaId(), SagaStep.CREATE_SHIPMENT);
                if (saga == null) {
                    return;
                }
                completeStep(saga, SagaStep.CREATE_SHIPMENT, "shipmentId=" + event.getShipmentId());
                complete(saga);
            }
            case SHIPMENT_FAILED -> {
                SagaInstance saga = lockRunning(event.getSagaId(), SagaStep.CREATE_SHIPMENT);
                if (saga == null) {
                    return;
                }
                failStep(saga, SagaStep.CREATE_SHIPMENT, event.getReason());
            }
            case SHIPMENT_CANCELLED -> acknowledgeCompensation(event.getSagaId(), SagaStep.CREATE_SHIPMENT);
            default -> {
                // dispatch/delivery updates are projected into the read model, not saga replies
            }
        }
    }

    // ---------------------------------------------------------------- transitions

    /** Credit orders over the threshold need finance sign-off; everything else skips it. */
    private SagaStep nextAfterReserve(SagaInstance saga) {
        boolean needsFinance = saga.getPaymentMethod() == PaymentMethod.CREDIT
                && saga.getTotal() != null
                && saga.getTotal().compareTo(financeThreshold) >= 0;

        if (needsFinance) {
            return SagaStep.FINANCE_APPROVAL;
        }

        recordStep(saga, SagaStep.FINANCE_APPROVAL, StepStatus.SKIPPED,
                saga.getPaymentMethod() == PaymentMethod.CREDIT
                        ? "below finance threshold"
                        : "card payment");
        return SagaStep.CONFIRM_STOCK;
    }

    private void advance(SagaInstance saga, SagaStep next, CustomerOrder order) {
        saga.setCurrentStep(next);
        saga.setLastStepAt(LocalDateTime.now());
        sagaRepository.save(saga);
        recordStep(saga, next, StepStatus.STARTED, null);

        List<OrderLine> lines = toLines(order);
        switch (next) {
            case RESERVE_STOCK -> sender.reserveStock(saga, lines);
            case FINANCE_APPROVAL -> sender.requestFinance(saga);
            case CONFIRM_STOCK -> sender.confirmStock(saga, lines);
            case AWARD_POINTS -> sender.awardPoints(saga);
            case CREATE_SHIPMENT -> sender.createShipment(saga, lines);
            case QUOTE_PRICE -> throw new IllegalStateException("QUOTE_PRICE is the entry step");
        }
    }

    private void complete(SagaInstance saga) {
        saga.setStatus(SagaStatus.COMPLETED);
        saga.setFinishedAt(LocalDateTime.now());
        sagaRepository.save(saga);

        CustomerOrder order = orderRepository.findById(saga.getOrderId()).orElseThrow();
        order.setStatus(OrderStatus.CONFIRMED);
        orderRepository.save(order);

        sender.publishOrderConfirmed(saga, order);
        log.info("Saga {} completed, order {} confirmed", saga.getSagaId(), order.getOrderId());
    }

    // ---------------------------------------------------------------- compensation

    /** Marks the current step failed and starts compensating everything already done. */
    private void failStep(SagaInstance saga, SagaStep step, String reason) {
        String cause = reason == null ? "step " + step + " failed" : reason;
        recordStep(saga, step, StepStatus.FAILED, cause);
        compensate(saga, cause);
    }

    void compensate(SagaInstance saga, String reason) {
        saga.setStatus(SagaStatus.COMPENSATING);
        saga.setFailureReason(reason);
        saga.setLastStepAt(LocalDateTime.now());

        Set<SagaStep> toUndo = completedStepsInReverse(saga.getSagaId());
        int issued = 0;

        for (SagaStep step : toUndo) {
            switch (step) {
                case RESERVE_STOCK, CONFIRM_STOCK -> {
                    // one release covers both: a pending reservation is cancelled,
                    // a confirmed one is restocked
                    if (!toUndo.contains(SagaStep.RESERVE_STOCK) || step == SagaStep.RESERVE_STOCK) {
                        sender.releaseStock(saga, toLines(orderRepository.findById(saga.getOrderId()).orElseThrow()));
                        issued++;
                    }
                }
                case FINANCE_APPROVAL -> {
                    sender.cancelFinance(saga);
                    issued++;
                }
                case AWARD_POINTS -> {
                    sender.reversePoints(saga);
                    issued++;
                }
                case CREATE_SHIPMENT -> {
                    sender.cancelShipment(saga);
                    issued++;
                }
                case QUOTE_PRICE -> {
                    // nothing was mutated by a quote
                }
            }
        }

        saga.setPendingCompensations(issued);
        sagaRepository.save(saga);
        log.warn("Saga {} compensating ({} commands): {}", saga.getSagaId(), issued, reason);

        if (issued == 0) {
            finaliseCancellation(saga);
        }
    }

    private void acknowledgeCompensation(String sagaId, SagaStep step) {
        Optional<SagaInstance> found = sagaRepository.findBySagaIdForUpdate(sagaId);
        if (found.isEmpty() || found.get().getStatus() != SagaStatus.COMPENSATING) {
            return;
        }

        SagaInstance saga = found.get();
        recordStep(saga, step, StepStatus.COMPENSATED, null);
        saga.setPendingCompensations(Math.max(0, saga.getPendingCompensations() - 1));
        saga.setLastStepAt(LocalDateTime.now());
        sagaRepository.save(saga);

        if (saga.getPendingCompensations() == 0) {
            finaliseCancellation(saga);
        }
    }

    private void finaliseCancellation(SagaInstance saga) {
        saga.setStatus(SagaStatus.COMPENSATED);
        saga.setFinishedAt(LocalDateTime.now());
        sagaRepository.save(saga);

        CustomerOrder order = orderRepository.findById(saga.getOrderId()).orElseThrow();
        order.setStatus(OrderStatus.CANCELLED);
        order.setCancellationReason(saga.getFailureReason());
        orderRepository.save(order);

        sender.publishOrderCancelled(saga, order);
        log.warn("Saga {} compensated, order {} cancelled: {}",
                saga.getSagaId(), order.getOrderId(), saga.getFailureReason());
    }

    /** Completed steps, newest first — the order compensations must run in. */
    private Set<SagaStep> completedStepsInReverse(String sagaId) {
        List<SagaStepRecord> records = new ArrayList<>(stepRepository.findBySagaIdOrderByIdAsc(sagaId));
        records.sort(Comparator.comparing(SagaStepRecord::getId).reversed());

        Set<SagaStep> steps = new LinkedHashSet<>();
        for (SagaStepRecord record : records) {
            if (record.getStatus() == StepStatus.COMPLETED) {
                steps.add(record.getStep());
            }
        }
        return steps;
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Loads a saga for a forward-path reply, taking a row lock so concurrent replies on
     * different topics cannot interleave. Returns null when the reply is stale — a retry
     * of an event we already processed, or a reply for a saga that has moved on.
     */
    private SagaInstance lockRunning(String sagaId, SagaStep expectedStep) {
        if (sagaId == null) {
            return null;
        }

        Optional<SagaInstance> found = sagaRepository.findBySagaIdForUpdate(sagaId);
        if (found.isEmpty()) {
            log.debug("No saga {} — ignoring reply", sagaId);
            return null;
        }

        SagaInstance saga = found.get();
        if (saga.getStatus() != SagaStatus.RUNNING || saga.getCurrentStep() != expectedStep) {
            log.debug("Saga {} is {} at {} — ignoring reply for {}",
                    sagaId, saga.getStatus(), saga.getCurrentStep(), expectedStep);
            return null;
        }
        return saga;
    }

    private void recordStep(SagaInstance saga, SagaStep step, StepStatus status, String detail) {
        stepRepository.save(SagaStepRecord.builder()
                .sagaId(saga.getSagaId())
                .step(step)
                .status(status)
                .detail(detail)
                .build());
    }

    private void completeStep(SagaInstance saga, SagaStep step, String detail) {
        recordStep(saga, step, StepStatus.COMPLETED, detail);
        saga.setLastStepAt(LocalDateTime.now());
        sagaRepository.save(saga);
    }

    private void applyQuoteToOrder(CustomerOrder order, PricingEvent event) {
        order.setSubtotal(event.getSubtotal());
        order.setDiscount(event.getDiscount());
        order.setDeliveryCharge(event.getDeliveryCharge());
        order.setTotal(event.getTotal());

        for (OrderItem item : order.getItems()) {
            event.getLines().stream()
                    .filter(line -> line.getProductCode().equals(item.getProductCode()))
                    .findFirst()
                    .ifPresent(line -> {
                        item.setUnitPrice(line.getUnitPrice());
                        item.setProductName(line.getProductName());
                    });
        }
    }

    private List<OrderLine> toLines(CustomerOrder order) {
        return order.getItems().stream()
                .map(item -> OrderLine.builder()
                        .productCode(item.getProductCode())
                        .productName(item.getProductName())
                        .quantity(item.getQuantity())
                        .unitPrice(item.getUnitPrice())
                        .build())
                .toList();
    }

    private List<String> safe(List<String> values) {
        return values == null ? List.of() : values;
    }
}
