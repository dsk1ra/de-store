package com.destore.messaging;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderEvent {

    public enum Type {
        ORDER_CREATED,
        ORDER_CONFIRMED,
        ORDER_CANCELLED
    }

    private Type type;
    private String orderId;
    private String sagaId;
    private String customerId;
    private String storeId;
    private List<OrderLine> lines;
    private BigDecimal subtotal;
    private BigDecimal discount;
    private BigDecimal deliveryCharge;
    private BigDecimal total;
    private String reason;
    private LocalDateTime occurredAt;
}
