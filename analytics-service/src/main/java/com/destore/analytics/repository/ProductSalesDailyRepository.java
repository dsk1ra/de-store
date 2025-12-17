package com.destore.analytics.repository;

import com.destore.analytics.dto.ProductSalesSummary;
import com.destore.analytics.entity.ProductSalesDaily;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ProductSalesDailyRepository extends JpaRepository<ProductSalesDaily, Long> {

    Optional<ProductSalesDaily> findBySalesDateAndProductCode(LocalDate salesDate, String productCode);

    List<ProductSalesDaily> findByProductCodeOrderBySalesDateDesc(String productCode);

    @Query("""
            select p.productCode as productCode,
                   max(p.productName) as productName,
                   sum(p.unitsSold) as unitsSold,
                   sum(p.revenue) as revenue
            from ProductSalesDaily p
            group by p.productCode
            order by sum(p.unitsSold) desc
            """)
    List<ProductSalesSummary> findTopSellers(Pageable pageable);

    @Query("""
            select p.productCode as productCode,
                   max(p.productName) as productName,
                   sum(p.unitsSold) as unitsSold,
                   sum(p.revenue) as revenue
            from ProductSalesDaily p
            where p.productCode = :productCode
            group by p.productCode
            """)
    Optional<ProductSalesSummary> findSummaryForProduct(@Param("productCode") String productCode);
}
