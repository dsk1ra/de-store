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
public class ClientCommand {

    public enum Type {
        AWARD_POINTS,
        REVERSE_POINTS
    }

    private Type type;
    private String sagaId;
    private String orderId;
    private String customerId;
    private BigDecimal amount;
}
