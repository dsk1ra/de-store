package com.destore.pricing.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class DeliveryChargeTest {

    private PricingService pricing;

    @BeforeEach
    void setUp() {
        pricing = new PricingService(null, null, null, null);
        ReflectionTestUtils.setField(pricing, "baseDeliveryCharge", new BigDecimal("4.99"));
        ReflectionTestUtils.setField(pricing, "freeDeliveryThreshold", new BigDecimal("50.00"));
        ReflectionTestUtils.setField(pricing, "freeDeliveryTiers", "GOLD,PLATINUM");
    }

    @Test
    void smallBasketPaysTheBaseCharge() {
        assertThat(pricing.deliveryCharge(new BigDecimal("20.00"), "BRONZE", false))
                .isEqualByComparingTo("4.99");
    }

    @Test
    void thresholdIsInclusive() {
        assertThat(pricing.deliveryCharge(new BigDecimal("49.99"), "BRONZE", false))
                .isEqualByComparingTo("4.99");
        assertThat(pricing.deliveryCharge(new BigDecimal("50.00"), "BRONZE", false))
                .isEqualByComparingTo("0");
    }

    @Test
    void upperTiersAlwaysShipFree() {
        assertThat(pricing.deliveryCharge(new BigDecimal("5.00"), "GOLD", false)).isEqualByComparingTo("0");
        assertThat(pricing.deliveryCharge(new BigDecimal("5.00"), "PLATINUM", false)).isEqualByComparingTo("0");
        assertThat(pricing.deliveryCharge(new BigDecimal("5.00"), "SILVER", false)).isEqualByComparingTo("4.99");
    }

    @Test
    void freeDeliveryPromotionBeatsEverything() {
        assertThat(pricing.deliveryCharge(new BigDecimal("1.00"), "BRONZE", true)).isEqualByComparingTo("0");
    }

    @Test
    void unknownCustomerStillGetsAPrice() {
        assertThat(pricing.deliveryCharge(new BigDecimal("10.00"), null, false)).isEqualByComparingTo("4.99");
    }
}
