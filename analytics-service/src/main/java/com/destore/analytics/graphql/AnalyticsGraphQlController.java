package com.destore.analytics.graphql;

import com.destore.analytics.dto.ProductSalesSummary;
import com.destore.analytics.entity.StoreSalesDaily;
import com.destore.analytics.service.AnalyticsService;
import lombok.RequiredArgsConstructor;
import org.springframework.graphql.data.federation.EntityMapping;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;

import java.math.BigDecimal;
import java.util.List;

@Controller
@RequiredArgsConstructor
public class AnalyticsGraphQlController {

    private final AnalyticsService analyticsService;

    @QueryMapping
    public List<ProductSalesSummary> topSellers(@Argument Integer limit) {
        return analyticsService.topSellers(limit == null ? 10 : limit);
    }

    @QueryMapping
    public List<StoreSalesDaily> storePerformance(@Argument String storeId) {
        return analyticsService.storePerformance(storeId, null, null);
    }

    /**
     * A product with no sales yet is still a valid reference — it reports zeroes
     * rather than breaking the whole federated response.
     */
    @EntityMapping(name = "Product")
    public ProductSalesView product(@Argument String productCode) {
        return analyticsService.productSummary(productCode)
                .map(summary -> new ProductSalesView(
                        summary.getProductCode(),
                        summary.getUnitsSold() == null ? 0 : summary.getUnitsSold().intValue(),
                        summary.getRevenue() == null ? BigDecimal.ZERO : summary.getRevenue()))
                .orElseGet(() -> new ProductSalesView(productCode, 0, BigDecimal.ZERO));
    }

    @SchemaMapping(typeName = "StoreSales", field = "salesDate")
    public String salesDate(StoreSalesDaily row) {
        return row.getSalesDate().toString();
    }

    public record ProductSalesView(String productCode, int unitsSold, BigDecimal revenue) {
    }
}
