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
public class ClientEvent {

    public enum Type {
        POINTS_AWARDED,
        POINTS_REVERSED,
        POINTS_FAILED,
        TIER_CHANGED
    }

    private Type type;
    private String sagaId;
    private String orderId;
    private String customerId;
    private String customerName;
    private Integer points;
    private String tier;
    private String previousTier;
    private String reason;
    private LocalDateTime occurredAt;
}
