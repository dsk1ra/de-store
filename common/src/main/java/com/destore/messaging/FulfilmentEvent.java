package com.destore.messaging;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class FulfilmentEvent {

    public enum Type {
        SHIPMENT_CREATED,
        SHIPMENT_FAILED,
        SHIPMENT_DISPATCHED,
        SHIPMENT_DELIVERED,
        SHIPMENT_CANCELLED
    }

    private Type type;
    private String sagaId;
    private String orderId;
    private String shipmentId;
    private String carrier;
    private String trackingReference;
    private String reason;
    private LocalDateTime occurredAt;
}
