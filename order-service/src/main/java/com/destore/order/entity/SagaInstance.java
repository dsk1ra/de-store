package com.destore.order.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "saga_instances")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SagaInstance {

    @Id
    @Column(length = 64)
    private String sagaId;

    @Column(nullable = false, length = 64)
    private String orderId;

    @Column(nullable = false, length = 64)
    private String customerId;

    @Column(nullable = false, length = 50)
    private String storeId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SagaStatus status;

    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private SagaStep currentStep;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentMethod paymentMethod;

    @Column(length = 300)
    private String deliveryAddress;

    @Column(precision = 10, scale = 2)
    private BigDecimal total;

    @Column(length = 300)
    private String failureReason;

    /** Outstanding compensating commands we are still waiting to be acknowledged. */
    @Builder.Default
    @Column(nullable = false)
    private Integer pendingCompensations = 0;

    @Column(nullable = false)
    private LocalDateTime startedAt;

    /** Bumped on every step transition; the timeout sweeper reads this. */
    @Column(nullable = false)
    private LocalDateTime lastStepAt;

    private LocalDateTime finishedAt;

    @PrePersist
    protected void onCreate() {
        if (startedAt == null) {
            startedAt = LocalDateTime.now();
        }
        lastStepAt = LocalDateTime.now();
    }
}
