package com.destore.messaging;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PricingCommand {

    public enum Type {
        QUOTE_PRICE
    }

    private Type type;
    private String sagaId;
    private String orderId;
    private String customerId;
    private String customerTier;
    private List<OrderLine> lines;
}
