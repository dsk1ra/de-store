package com.destore.messaging;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InventoryEvent {

    public enum Type {
        STOCK_RESERVED,
        STOCK_RESERVATION_FAILED,
        STOCK_CONFIRMED,
        STOCK_RELEASED,
        LOW_STOCK
    }

    private Type type;
    private String sagaId;
    private String orderId;
    private String productCode;
    private String storeId;
    private Integer quantity;
    private Integer threshold;
    private List<String> reservationIds;
    private String reason;
    private LocalDateTime occurredAt;
}
