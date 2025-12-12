package com.destore.analytics.service;

import com.destore.analytics.dto.ProductSalesSummary;
import com.destore.analytics.entity.ProductSalesDaily;
import com.destore.analytics.entity.StoreSalesDaily;
import com.destore.analytics.repository.ProductSalesDailyRepository;
import com.destore.analytics.repository.StoreSalesDailyRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class AnalyticsService {

    private final ProductSalesDailyRepository productSales;
    private final StoreSalesDailyRepository storeSales;

    public List<ProductSalesSummary> topSellers(int limit) {
        return productSales.findTopSellers(PageRequest.of(0, Math.max(1, limit)));
    }

    public Optional<ProductSalesSummary> productSummary(String productCode) {
        return productSales.findSummaryForProduct(productCode);
    }

    public List<ProductSalesDaily> productHistory(String productCode) {
        return productSales.findByProductCodeOrderBySalesDateDesc(productCode);
    }

    public List<StoreSalesDaily> storePerformance(String storeId, LocalDate from, LocalDate to) {
        if (storeId != null && !storeId.isBlank()) {
            return storeSales.findByStoreIdOrderBySalesDateDesc(storeId);
        }
        if (from != null && to != null) {
            return storeSales.findBySalesDateBetweenOrderBySalesDateDesc(from, to);
        }
        return storeSales.findAll();
    }
}
