package com.destore.pricing.graphql;

import com.destore.pricing.entity.Product;
import com.destore.pricing.entity.Promotion;
import com.destore.pricing.service.PricingService;
import lombok.RequiredArgsConstructor;
import org.springframework.graphql.data.federation.EntityMapping;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;

import java.util.Arrays;
import java.util.List;

@Controller
@RequiredArgsConstructor
public class PricingGraphQlController {

    private final PricingService pricingService;

    @QueryMapping
    public Product product(@Argument String productCode) {
        return pricingService.getProduct(productCode);
    }

    @QueryMapping
    public List<Product> products() {
        return pricingService.getAllProducts();
    }

    @QueryMapping
    public List<Promotion> activePromotions() {
        return pricingService.getActivePromotions();
    }

    /** Resolves Product references arriving from inventory or analytics. */
    @EntityMapping(name = "Product")
    public Product productEntity(@Argument String productCode) {
        return pricingService.getProduct(productCode);
    }

    @SchemaMapping(typeName = "Product", field = "promotions")
    public List<Promotion> promotions(Product product) {
        return pricingService.getActivePromotions().stream()
                .filter(promo -> promo.getApplicableProducts() != null
                        && Arrays.asList(promo.getApplicableProducts().split(","))
                        .contains(product.getProductCode()))
                .toList();
    }

    @SchemaMapping(typeName = "Promotion", field = "promotionType")
    public String promotionType(Promotion promotion) {
        return promotion.getPromotionType().name();
    }

    @SchemaMapping(typeName = "Promotion", field = "startDate")
    public String startDate(Promotion promotion) {
        return promotion.getStartDate() == null ? null : promotion.getStartDate().toString();
    }

    @SchemaMapping(typeName = "Promotion", field = "endDate")
    public String endDate(Promotion promotion) {
        return promotion.getEndDate() == null ? null : promotion.getEndDate().toString();
    }
}
