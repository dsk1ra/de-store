package com.destore.pricing.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PriceCalculationRequest {
    private List<Item> items;
    
    /** Optional: tier-exclusive promotions and free delivery depend on it. */
    private String customerId;
    
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Item {
        private String productCode;
        private Integer quantity;
    }
}
