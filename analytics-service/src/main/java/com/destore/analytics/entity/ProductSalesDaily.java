package com.destore.analytics.entity;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Read-side rollup. One row per product per day, incremented by consuming order
 * events — never joined back to the order service's tables.
 */
@Entity
@Table(name = "product_sales_daily", uniqueConstraints = {
        @UniqueConstraint(name = "uk_product_day", columnNames = {"salesDate", "productCode"})
})
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductSalesDaily {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private LocalDate salesDate;

    @Column(nullable = false, length = 50)
    private String productCode;

    @Column(length = 200)
    private String productName;

    @Builder.Default
    @Column(nullable = false)
    private Integer unitsSold = 0;

    @Builder.Default
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal revenue = BigDecimal.ZERO;
}
