package com.destore.order.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderResponse {
    private String orderId;
    private String sagaId;
    private String customerId;
    private String storeId;
    private String status;
    private BigDecimal total;
    private String message;
    private LocalDateTime placedAt;
}
