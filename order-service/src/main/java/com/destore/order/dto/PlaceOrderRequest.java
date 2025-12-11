package com.destore.order.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlaceOrderRequest {

    @NotBlank(message = "customerId is required")
    private String customerId;

    @NotBlank(message = "storeId is required")
    private String storeId;

    /** CARD or CREDIT. CREDIT orders go through the finance approval step. */
    private String paymentMethod;

    private String deliveryAddress;

    @NotEmpty(message = "at least one item is required")
    private List<Item> items;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Item {

        @NotBlank(message = "productCode is required")
        private String productCode;

        @Positive(message = "quantity must be positive")
        private Integer quantity;
    }
}
