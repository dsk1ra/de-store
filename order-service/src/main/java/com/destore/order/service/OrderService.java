package com.destore.order.service;

import com.destore.messaging.OrderLine;
import com.destore.order.dto.OrderResponse;
import com.destore.order.dto.PlaceOrderRequest;
import com.destore.order.entity.*;
import com.destore.order.repository.OrderRepository;
import com.destore.order.repository.OrderViewRepository;
import com.destore.order.repository.SagaInstanceRepository;
import com.destore.order.saga.SagaCommandSender;
import com.destore.order.saga.SagaOrchestrator;
import com.destore.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrderService {

    private final OrderRepository orderRepository;
    private final OrderViewRepository orderViewRepository;
    private final SagaInstanceRepository sagaRepository;
    private final SagaOrchestrator orchestrator;
    private final SagaCommandSender sender;

    /** Command side: writes the order, starts the saga, returns immediately. */
    @Transactional
    public OrderResponse placeOrder(PlaceOrderRequest request) {
        String orderId = UUID.randomUUID().toString();
        String sagaId = UUID.randomUUID().toString();
        PaymentMethod paymentMethod = parsePaymentMethod(request.getPaymentMethod());

        CustomerOrder order = CustomerOrder.builder()
                .orderId(orderId)
                .customerId(request.getCustomerId())
                .storeId(request.getStoreId())
                .status(OrderStatus.PENDING)
                .paymentMethod(paymentMethod)
                .deliveryAddress(request.getDeliveryAddress())
                .items(new ArrayList<>())
                .build();

        for (PlaceOrderRequest.Item item : request.getItems()) {
            order.getItems().add(OrderItem.builder()
                    .order(order)
                    .productCode(item.getProductCode())
                    .quantity(item.getQuantity())
                    .build());
        }
        orderRepository.save(order);

        SagaInstance saga = sagaRepository.save(SagaInstance.builder()
                .sagaId(sagaId)
                .orderId(orderId)
                .customerId(request.getCustomerId())
                .storeId(request.getStoreId())
                .status(SagaStatus.RUNNING)
                .currentStep(SagaStep.QUOTE_PRICE)
                .paymentMethod(paymentMethod)
                .deliveryAddress(request.getDeliveryAddress())
                .build());

        List<OrderLine> lines = order.getItems().stream()
                .map(item -> OrderLine.builder()
                        .productCode(item.getProductCode())
                        .quantity(item.getQuantity())
                        .build())
                .toList();

        sender.publishOrderCreated(saga, order, lines);
        orchestrator.start(saga, lines);

        return OrderResponse.builder()
                .orderId(orderId)
                .sagaId(sagaId)
                .customerId(order.getCustomerId())
                .storeId(order.getStoreId())
                .status(order.getStatus().name())
                .message("Order accepted, saga started")
                .placedAt(order.getCreatedAt())
                .build();
    }

    /** Query side: never touches the write model. */
    public OrderView getOrder(String orderId) {
        return orderViewRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderId));
    }

    public List<OrderView> getOrders(String customerId, String status) {
        if (customerId != null && !customerId.isBlank()) {
            return orderViewRepository.findByCustomerIdOrderByPlacedAtDesc(customerId);
        }
        if (status != null && !status.isBlank()) {
            return orderViewRepository.findByStatusOrderByPlacedAtDesc(status.toUpperCase());
        }
        return orderViewRepository.findAll();
    }

    public SagaInstance getSagaForOrder(String orderId) {
        return sagaRepository.findByOrderId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Saga for order", orderId));
    }

    private PaymentMethod parsePaymentMethod(String value) {
        if (value == null || value.isBlank()) {
            return PaymentMethod.CARD;
        }
        try {
            return PaymentMethod.valueOf(value.toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new com.destore.exception.InvalidRequestException(
                    "paymentMethod must be CARD or CREDIT, got: " + value);
        }
    }
}
