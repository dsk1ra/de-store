package com.destore.pricing.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Local projection of a customer's loyalty tier, maintained from client events.
 * Pricing needs the tier on every quote and must not make a blocking call to the
 * client service to get it.
 */
@Entity
@Table(name = "customer_tier_view")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CustomerTierView {

    @Id
    @Column(length = 64)
    private String customerId;

    @Column(length = 200)
    private String customerName;

    @Column(nullable = false, length = 20)
    private String tier;

    private LocalDateTime updatedAt;
}
