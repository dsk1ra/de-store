package com.destore.fulfilment.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "shipments", indexes = {
        @Index(name = "idx_shipment_order", columnList = "orderId"),
        @Index(name = "idx_shipment_status", columnList = "status")
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Shipment {

    @Id
    @Column(length = 64)
    private String shipmentId;

    @Column(nullable = false, length = 64)
    private String orderId;

    @Column(nullable = false, length = 64)
    private String customerId;

    @Column(length = 50)
    private String storeId;

    @Column(length = 300)
    private String deliveryAddress;

    @Column(length = 100)
    private String carrier;

    @Column(length = 64)
    private String trackingReference;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ShipmentStatus status;

    @Column(nullable = false)
    private Integer itemCount;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    private LocalDateTime dispatchedAt;

    private LocalDateTime deliveredAt;

    private LocalDateTime cancelledAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }
}
