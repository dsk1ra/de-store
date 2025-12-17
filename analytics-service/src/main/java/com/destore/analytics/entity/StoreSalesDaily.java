package com.destore.analytics.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "store_sales_daily", uniqueConstraints = {
        @UniqueConstraint(name = "uk_store_day", columnNames = {"salesDate", "storeId"})
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StoreSalesDaily {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private LocalDate salesDate;

    @Column(nullable = false, length = 50)
    private String storeId;

    @Builder.Default
    @Column(nullable = false)
    private Integer orderCount = 0;

    @Builder.Default
    @Column(nullable = false)
    private Integer cancelledCount = 0;

    @Builder.Default
    @Column(nullable = false)
    private Integer deliveredCount = 0;

    @Builder.Default
    @Column(nullable = false, precision = 14, scale = 2)
    private BigDecimal revenue = BigDecimal.ZERO;
}
