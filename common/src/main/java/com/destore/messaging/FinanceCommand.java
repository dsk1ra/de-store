package com.destore.messaging;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FinanceCommand {

    public enum Type {
        REQUEST_FINANCE,
        CANCEL_FINANCE
    }

    private Type type;
    private String sagaId;
    private String orderId;
    private String customerId;
    private BigDecimal amount;
    private String requestId;
}
