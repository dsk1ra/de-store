package com.destore.order.controller;

import com.destore.dto.ApiResponse;
import com.destore.order.dto.OrderResponse;
import com.destore.order.dto.PlaceOrderRequest;
import com.destore.order.entity.OrderView;
import com.destore.order.entity.SagaInstance;
import com.destore.order.entity.SagaStepRecord;
import com.destore.order.repository.SagaStepRepository;
import com.destore.order.service.OrderService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;
    private final SagaStepRepository stepRepository;

    @PostMapping
    public ResponseEntity<ApiResponse<OrderResponse>> placeOrder(@Valid @RequestBody PlaceOrderRequest request) {
        OrderResponse response = orderService.placeOrder(request);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(ApiResponse.success("Order accepted", response));
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<ApiResponse<OrderView>> getOrder(@PathVariable String orderId) {
        return ResponseEntity.ok(ApiResponse.success(orderService.getOrder(orderId)));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<OrderView>>> getOrders(
            @RequestParam(required = false) String customerId,
            @RequestParam(required = false) String status) {
        return ResponseEntity.ok(ApiResponse.success(orderService.getOrders(customerId, status)));
    }

    /** Saga state and step history — the audit trail for a given order. */
    @GetMapping("/{orderId}/saga")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getSaga(@PathVariable String orderId) {
        SagaInstance saga = orderService.getSagaForOrder(orderId);
        List<SagaStepRecord> steps = stepRepository.findBySagaIdOrderByIdAsc(saga.getSagaId());
        return ResponseEntity.ok(ApiResponse.success(Map.of("saga", saga, "steps", steps)));
    }
}
