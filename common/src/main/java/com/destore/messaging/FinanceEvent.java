package com.destore.messaging;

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
public class FinanceEvent {

    public enum Type {
        FINANCE_APPROVED,
        FINANCE_REJECTED,
        FINANCE_CANCELLED
    }

    private Type type;
    private String sagaId;
    private String orderId;
    private String customerId;
    private String requestId;
    private BigDecimal amount;
    private String reason;
    private LocalDateTime occurredAt;
}
