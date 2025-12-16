package com.destore.order.graphql;

import com.destore.messaging.OrderLine;
import com.destore.order.dto.OrderResponse;
import com.destore.order.dto.PlaceOrderRequest;
import com.destore.order.entity.OrderView;
import com.destore.order.repository.OrderViewRepository;
import com.destore.order.service.OrderService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.graphql.data.federation.EntityMapping;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;

import java.util.List;

@Controller
@RequiredArgsConstructor
@Slf4j
public class OrderGraphQlController {

    private final OrderService orderService;
    private final OrderViewRepository orderViews;
    private final ObjectMapper objectMapper;

    // ---------------------------------------------------------------- queries

    @QueryMapping
    public OrderView order(@Argument String orderId) {
        return orderViews.findById(orderId).orElse(null);
    }

    @QueryMapping
    public List<OrderView> orders(@Argument String customerId, @Argument String status) {
        return orderService.getOrders(customerId, status);
    }

    @EntityMapping(name = "Order")
    public OrderView orderEntity(@Argument String orderId) {
        return orderViews.findById(orderId).orElse(null);
    }

    @EntityMapping(name = "Customer")
    public CustomerRef customer(@Argument String customerId) {
        return new CustomerRef(customerId);
    }

    @SchemaMapping(typeName = "Customer", field = "orders")
    public List<OrderView> ordersOf(CustomerRef customer) {
        return orderViews.findByCustomerIdOrderByPlacedAtDesc(customer.customerId());
    }

    /** Lines are denormalised into the view as JSON; the graph unpacks them again. */
    @SchemaMapping(typeName = "Order", field = "items")
    public List<OrderLine> items(OrderView view) {
        if (view.getItemsJson() == null || view.getItemsJson().isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(view.getItemsJson(), new TypeReference<List<OrderLine>>() {
            });
        } catch (Exception ex) {
            log.error("Could not read order lines for {}", view.getOrderId(), ex);
            return List.of();
        }
    }

    @SchemaMapping(typeName = "Order", field = "placedAt")
    public String placedAt(OrderView view) {
        return view.getPlacedAt() == null ? null : view.getPlacedAt().toString();
    }

    // ---------------------------------------------------------------- mutation

    @MutationMapping
    public OrderResponse placeOrder(@Argument PlaceOrderInput input) {
        return orderService.placeOrder(PlaceOrderRequest.builder()
                .customerId(input.customerId())
                .storeId(input.storeId())
                .paymentMethod(input.paymentMethod())
                .deliveryAddress(input.deliveryAddress())
                .items(input.items().stream()
                        .map(item -> PlaceOrderRequest.Item.builder()
                                .productCode(item.productCode())
                                .quantity(item.quantity())
                                .build())
                        .toList())
                .build());
    }

    public record PlaceOrderInput(String customerId, String storeId, String paymentMethod,
                                  String deliveryAddress, List<OrderLineInput> items) {
    }

    public record OrderLineInput(String productCode, Integer quantity) {
    }

    public record CustomerRef(String customerId) {
    }
}
