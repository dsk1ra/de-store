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
public class PricingEvent {

    public enum Type {
        PRICE_QUOTED,
        PRICE_QUOTE_FAILED
    }

    private Type type;
    private String sagaId;
    private String orderId;
    private List<OrderLine> lines;
    private BigDecimal subtotal;
    private BigDecimal discount;
    private BigDecimal deliveryCharge;
    private BigDecimal total;
    private List<String> appliedPromotions;
    private String reason;
    private LocalDateTime occurredAt;
}
