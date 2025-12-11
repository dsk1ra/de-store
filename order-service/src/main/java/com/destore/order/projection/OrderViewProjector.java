package com.destore.order.projection;

import com.destore.messaging.*;
import com.destore.order.entity.OrderView;
import com.destore.order.repository.OrderViewRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * CQRS read side. Runs in its own consumer group so the projection can be rebuilt by
 * resetting offsets without replaying commands through the orchestrator, and lags the
 * write model rather than blocking it.
 *
 * <p>Every write here is an upsert keyed on order id: events from six topics arrive in
 * no guaranteed cross-topic order, so each handler fills in only the fields it owns.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class OrderViewProjector {

    private static final String GROUP = "order-view";

    private final OrderViewRepository views;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = Topics.ORDER_EVENTS, groupId = GROUP,
            properties = {"spring.json.value.default.type=com.destore.messaging.OrderEvent"})
    @Transactional
    public void onOrderEvent(OrderEvent event) {
        OrderView view = upsert(event.getOrderId());
        view.setCustomerId(event.getCustomerId());
        view.setStoreId(event.getStoreId());

        switch (event.getType()) {
            case ORDER_CREATED -> {
                view.setStatus("PENDING");
                view.setPlacedAt(event.getOccurredAt() == null ? LocalDateTime.now() : event.getOccurredAt());
                view.setItemsJson(toJson(event.getLines()));
            }
            case ORDER_CONFIRMED -> {
                view.setStatus("CONFIRMED");
                applyTotals(view, event);
                view.setItemsJson(toJson(event.getLines()));
            }
            case ORDER_CANCELLED -> {
                view.setStatus("CANCELLED");
                view.setCancellationReason(event.getReason());
                applyTotals(view, event);
            }
        }
        save(view);
    }

    @KafkaListener(topics = Topics.PRICING_EVENTS, groupId = GROUP,
            properties = {"spring.json.value.default.type=com.destore.messaging.PricingEvent"})
    @Transactional
    public void onPricingEvent(PricingEvent event) {
        if (event.getType() != PricingEvent.Type.PRICE_QUOTED) {
            return;
        }

        OrderView view = upsert(event.getOrderId());
        view.setSubtotal(event.getSubtotal());
        view.setDiscount(event.getDiscount());
        view.setDeliveryCharge(event.getDeliveryCharge());
        view.setTotal(event.getTotal());
        view.setItemsJson(toJson(event.getLines()));
        if (event.getAppliedPromotions() != null) {
            view.setAppliedPromotions(String.join(",", event.getAppliedPromotions()));
        }
        save(view);
    }

    @KafkaListener(topics = Topics.FINANCE_EVENTS, groupId = GROUP,
            properties = {"spring.json.value.default.type=com.destore.messaging.FinanceEvent"})
    @Transactional
    public void onFinanceEvent(FinanceEvent event) {
        if (event.getOrderId() == null) {
            return;
        }

        OrderView view = upsert(event.getOrderId());
        view.setFinanceStatus(switch (event.getType()) {
            case FINANCE_APPROVED -> "APPROVED";
            case FINANCE_REJECTED -> "REJECTED";
            case FINANCE_CANCELLED -> "CANCELLED";
        });
        view.setFinanceRequestId(event.getRequestId());
        save(view);
    }

    @KafkaListener(topics = Topics.CLIENT_EVENTS, groupId = GROUP,
            properties = {"spring.json.value.default.type=com.destore.messaging.ClientEvent"})
    @Transactional
    public void onClientEvent(ClientEvent event) {
        if (event.getOrderId() == null) {
            return;
        }

        OrderView view = upsert(event.getOrderId());
        view.setCustomerName(event.getCustomerName());
        view.setCustomerTier(event.getTier());

        switch (event.getType()) {
            case POINTS_AWARDED -> view.setPointsAwarded(event.getPoints());
            case POINTS_REVERSED -> view.setPointsAwarded(0);
            default -> {
                // TIER_CHANGED / POINTS_FAILED only refresh the customer columns above
            }
        }
        save(view);
    }

    @KafkaListener(topics = Topics.FULFILMENT_EVENTS, groupId = GROUP,
            properties = {"spring.json.value.default.type=com.destore.messaging.FulfilmentEvent"})
    @Transactional
    public void onFulfilmentEvent(FulfilmentEvent event) {
        if (event.getOrderId() == null) {
            return;
        }

        OrderView view = upsert(event.getOrderId());
        view.setShipmentId(event.getShipmentId());
        view.setTrackingReference(event.getTrackingReference());
        view.setShipmentStatus(switch (event.getType()) {
            case SHIPMENT_CREATED -> "CREATED";
            case SHIPMENT_DISPATCHED -> "DISPATCHED";
            case SHIPMENT_DELIVERED -> "DELIVERED";
            case SHIPMENT_CANCELLED -> "CANCELLED";
            case SHIPMENT_FAILED -> "FAILED";
        });
        save(view);
    }

    // ---------------------------------------------------------------- helpers

    /**
     * Events for one order arrive on six topics, so any of them can be the first to
     * reach the projection. A stub row is created on first sight and enriched later.
     */
    private OrderView upsert(String orderId) {
        return views.findById(orderId).orElseGet(() -> OrderView.builder()
                .orderId(orderId)
                .customerId("")
                .storeId("")
                .status("PENDING")
                .placedAt(LocalDateTime.now())
                .build());
    }

    private void applyTotals(OrderView view, OrderEvent event) {
        if (event.getTotal() != null) {
            view.setSubtotal(event.getSubtotal());
            view.setDiscount(event.getDiscount());
            view.setDeliveryCharge(event.getDeliveryCharge());
            view.setTotal(event.getTotal());
        }
    }

    private void save(OrderView view) {
        view.setUpdatedAt(LocalDateTime.now());
        views.save(view);
    }

    private String toJson(List<OrderLine> lines) {
        if (lines == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(lines);
        } catch (JsonProcessingException ex) {
            log.error("Could not serialise order lines", ex);
            return null;
        }
    }
}
