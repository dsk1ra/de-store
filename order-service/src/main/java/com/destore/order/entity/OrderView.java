package com.destore.order.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * CQRS read model: denormalised, built purely by consuming events, never written
 * to by the command side. Queries (REST and GraphQL) only ever read this table.
 */
@Entity
@Table(name = "order_view", indexes = {
        @Index(name = "idx_order_view_customer", columnList = "customerId"),
        @Index(name = "idx_order_view_status", columnList = "status")
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderView {

    @Id
    @Column(length = 64)
    private String orderId;

    @Column(nullable = false, length = 64)
    private String customerId;

    @Column(length = 200)
    private String customerName;

    @Column(length = 20)
    private String customerTier;

    @Column(nullable = false, length = 50)
    private String storeId;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(precision = 10, scale = 2)
    private BigDecimal subtotal;

    @Column(precision = 10, scale = 2)
    private BigDecimal discount;

    @Column(precision = 10, scale = 2)
    private BigDecimal deliveryCharge;

    @Column(precision = 10, scale = 2)
    private BigDecimal total;

    @Column(columnDefinition = "TEXT")
    private String itemsJson;

    @Column(columnDefinition = "TEXT")
    private String appliedPromotions;

    @Column(length = 30)
    private String financeStatus;

    @Column(length = 64)
    private String financeRequestId;

    @Column(length = 30)
    private String shipmentStatus;

    @Column(length = 64)
    private String shipmentId;

    @Column(length = 64)
    private String trackingReference;

    private Integer pointsAwarded;

    @Column(length = 300)
    private String cancellationReason;

    @Column(nullable = false)
    private LocalDateTime placedAt;

    private LocalDateTime updatedAt;
}
