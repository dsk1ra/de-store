package com.destore.analytics.dto;

import java.math.BigDecimal;

/** Projection for the aggregate query behind top sellers. */
public interface ProductSalesSummary {

    String getProductCode();

    String getProductName();

    Long getUnitsSold();

    BigDecimal getRevenue();
}
