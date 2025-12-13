package com.destore.notification.listener;

import com.destore.messaging.*;
import com.destore.notification.entity.NotificationType;
import com.destore.notification.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Subscribes to the same topics the saga uses but takes part in none of it: a
 * notification failing must never hold up an order.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class EventNotificationListener {

    private static final String GROUP = "notification-service";

    private final NotificationService notifications;

    @KafkaListener(topics = Topics.INVENTORY_EVENTS, groupId = GROUP,
            properties = {"spring.json.value.default.type=com.destore.messaging.InventoryEvent"})
    public void onInventoryEvent(InventoryEvent event) {
        if (event.getType() != InventoryEvent.Type.LOW_STOCK) {
            return;
        }

        notifications.record(
                NotificationType.LOW_STOCK,
                "store-manager@" + safe(event.getStoreId()),
                "Low stock: " + event.getProductCode(),
                "Product %s at store %s is down to %d units (threshold %d). Reorder from central inventory."
                        .formatted(event.getProductCode(), safe(event.getStoreId()),
                                event.getQuantity(), event.getThreshold()),
                event.getProductCode());
    }

    @KafkaListener(topics = Topics.ORDER_EVENTS, groupId = GROUP,
            properties = {"spring.json.value.default.type=com.destore.messaging.OrderEvent"})
    public void onOrderEvent(OrderEvent event) {
        switch (event.getType()) {
            case ORDER_CONFIRMED -> notifications.record(
                    NotificationType.ORDER_CONFIRMED,
                    "customer:" + event.getCustomerId(),
                    "Order confirmed",
                    "Your order %s has been confirmed. Total: %s.".formatted(event.getOrderId(), event.getTotal()),
                    event.getOrderId());
            case ORDER_CANCELLED -> notifications.record(
                    NotificationType.ORDER_CANCELLED,
                    "customer:" + event.getCustomerId(),
                    "Order cancelled",
                    "Your order %s could not be completed: %s".formatted(event.getOrderId(), event.getReason()),
                    event.getOrderId());
            case ORDER_CREATED -> {
                // nothing to tell the customer until the saga resolves
            }
        }
    }

    @KafkaListener(topics = Topics.FINANCE_EVENTS, groupId = GROUP,
            properties = {"spring.json.value.default.type=com.destore.messaging.FinanceEvent"})
    public void onFinanceEvent(FinanceEvent event) {
        if (event.getType() == FinanceEvent.Type.FINANCE_CANCELLED) {
            return;
        }

        boolean approved = event.getType() == FinanceEvent.Type.FINANCE_APPROVED;
        notifications.record(
                NotificationType.FINANCE_DECISION,
                "customer:" + event.getCustomerId(),
                approved ? "Finance approved" : "Finance declined",
                "Finance request %s for %s was %s.%s".formatted(
                        event.getRequestId(), event.getAmount(),
                        approved ? "approved" : "declined",
                        event.getReason() == null ? "" : " Reason: " + event.getReason()),
                event.getRequestId());
    }

    @KafkaListener(topics = Topics.FULFILMENT_EVENTS, groupId = GROUP,
            properties = {"spring.json.value.default.type=com.destore.messaging.FulfilmentEvent"})
    public void onFulfilmentEvent(FulfilmentEvent event) {
        if (event.getType() != FulfilmentEvent.Type.SHIPMENT_DISPATCHED
                && event.getType() != FulfilmentEvent.Type.SHIPMENT_DELIVERED) {
            return;
        }

        boolean delivered = event.getType() == FulfilmentEvent.Type.SHIPMENT_DELIVERED;
        notifications.record(
                NotificationType.SHIPMENT_UPDATE,
                "order:" + event.getOrderId(),
                delivered ? "Order delivered" : "Order dispatched",
                "Shipment %s (%s, tracking %s) for order %s is %s.".formatted(
                        event.getShipmentId(), event.getCarrier(), event.getTrackingReference(),
                        event.getOrderId(), delivered ? "delivered" : "on its way"),
                event.getOrderId());
    }

    private String safe(String value) {
        return value == null ? "unknown" : value;
    }
}
