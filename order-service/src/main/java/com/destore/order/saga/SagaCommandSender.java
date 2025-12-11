package com.destore.order.saga;

import com.destore.messaging.*;
import com.destore.order.entity.CustomerOrder;
import com.destore.order.entity.SagaInstance;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Every message the orchestrator emits. Keyed by order id so all traffic for one
 * order lands on the same partition and stays ordered.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SagaCommandSender {

    private final KafkaTemplate<String, Object> kafka;

    void quotePrice(SagaInstance saga, List<OrderLine> lines) {
        send(Topics.PRICING_COMMANDS, saga, PricingCommand.builder()
                .type(PricingCommand.Type.QUOTE_PRICE)
                .sagaId(saga.getSagaId())
                .orderId(saga.getOrderId())
                .customerId(saga.getCustomerId())
                .lines(lines)
                .build());
    }

    void reserveStock(SagaInstance saga, List<OrderLine> lines) {
        send(Topics.INVENTORY_COMMANDS, saga, inventory(InventoryCommand.Type.RESERVE_STOCK, saga, lines));
    }

    void confirmStock(SagaInstance saga, List<OrderLine> lines) {
        send(Topics.INVENTORY_COMMANDS, saga, inventory(InventoryCommand.Type.CONFIRM_STOCK, saga, lines));
    }

    void releaseStock(SagaInstance saga, List<OrderLine> lines) {
        send(Topics.INVENTORY_COMMANDS, saga, inventory(InventoryCommand.Type.RELEASE_STOCK, saga, lines));
    }

    void requestFinance(SagaInstance saga) {
        send(Topics.FINANCE_COMMANDS, saga, FinanceCommand.builder()
                .type(FinanceCommand.Type.REQUEST_FINANCE)
                .sagaId(saga.getSagaId())
                .orderId(saga.getOrderId())
                .customerId(saga.getCustomerId())
                .amount(saga.getTotal())
                .build());
    }

    void cancelFinance(SagaInstance saga) {
        send(Topics.FINANCE_COMMANDS, saga, FinanceCommand.builder()
                .type(FinanceCommand.Type.CANCEL_FINANCE)
                .sagaId(saga.getSagaId())
                .orderId(saga.getOrderId())
                .customerId(saga.getCustomerId())
                .amount(saga.getTotal())
                .build());
    }

    void awardPoints(SagaInstance saga) {
        send(Topics.CLIENT_COMMANDS, saga, ClientCommand.builder()
                .type(ClientCommand.Type.AWARD_POINTS)
                .sagaId(saga.getSagaId())
                .orderId(saga.getOrderId())
                .customerId(saga.getCustomerId())
                .amount(saga.getTotal())
                .build());
    }

    void reversePoints(SagaInstance saga) {
        send(Topics.CLIENT_COMMANDS, saga, ClientCommand.builder()
                .type(ClientCommand.Type.REVERSE_POINTS)
                .sagaId(saga.getSagaId())
                .orderId(saga.getOrderId())
                .customerId(saga.getCustomerId())
                .amount(saga.getTotal())
                .build());
    }

    void createShipment(SagaInstance saga, List<OrderLine> lines) {
        send(Topics.FULFILMENT_COMMANDS, saga, FulfilmentCommand.builder()
                .type(FulfilmentCommand.Type.CREATE_SHIPMENT)
                .sagaId(saga.getSagaId())
                .orderId(saga.getOrderId())
                .customerId(saga.getCustomerId())
                .storeId(saga.getStoreId())
                .deliveryAddress(saga.getDeliveryAddress())
                .lines(lines)
                .build());
    }

    void cancelShipment(SagaInstance saga) {
        send(Topics.FULFILMENT_COMMANDS, saga, FulfilmentCommand.builder()
                .type(FulfilmentCommand.Type.CANCEL_SHIPMENT)
                .sagaId(saga.getSagaId())
                .orderId(saga.getOrderId())
                .customerId(saga.getCustomerId())
                .storeId(saga.getStoreId())
                .build());
    }

    public void publishOrderCreated(SagaInstance saga, CustomerOrder order, List<OrderLine> lines) {
        send(Topics.ORDER_EVENTS, saga, orderEvent(OrderEvent.Type.ORDER_CREATED, saga, order, lines));
    }

    void publishOrderConfirmed(SagaInstance saga, CustomerOrder order) {
        send(Topics.ORDER_EVENTS, saga, orderEvent(OrderEvent.Type.ORDER_CONFIRMED, saga, order, lines(order)));
    }

    void publishOrderCancelled(SagaInstance saga, CustomerOrder order) {
        OrderEvent event = orderEvent(OrderEvent.Type.ORDER_CANCELLED, saga, order, lines(order));
        event.setReason(saga.getFailureReason());
        send(Topics.ORDER_EVENTS, saga, event);
    }

    private InventoryCommand inventory(InventoryCommand.Type type, SagaInstance saga, List<OrderLine> lines) {
        return InventoryCommand.builder()
                .type(type)
                .sagaId(saga.getSagaId())
                .orderId(saga.getOrderId())
                .storeId(saga.getStoreId())
                .lines(lines)
                .build();
    }

    private OrderEvent orderEvent(OrderEvent.Type type, SagaInstance saga, CustomerOrder order, List<OrderLine> lines) {
        return OrderEvent.builder()
                .type(type)
                .orderId(order.getOrderId())
                .sagaId(saga.getSagaId())
                .customerId(order.getCustomerId())
                .storeId(order.getStoreId())
                .lines(lines)
                .subtotal(order.getSubtotal())
                .discount(order.getDiscount())
                .deliveryCharge(order.getDeliveryCharge())
                .total(order.getTotal())
                .occurredAt(LocalDateTime.now())
                .build();
    }

    private List<OrderLine> lines(CustomerOrder order) {
        return order.getItems().stream()
                .map(item -> OrderLine.builder()
                        .productCode(item.getProductCode())
                        .productName(item.getProductName())
                        .quantity(item.getQuantity())
                        .unitPrice(item.getUnitPrice())
                        .build())
                .toList();
    }

    private void send(String topic, SagaInstance saga, Object payload) {
        kafka.send(topic, saga.getOrderId(), payload);
        log.debug("-> {} [{}] {}", topic, saga.getOrderId(), payload.getClass().getSimpleName());
    }
}
