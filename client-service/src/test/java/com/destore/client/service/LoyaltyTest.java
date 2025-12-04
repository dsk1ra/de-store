package com.destore.client.service;

import com.destore.client.entity.LoyaltyTier;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tier boundaries and the points multiplier are the whole loyalty scheme; getting
 * either off by one changes what every customer earns.
 */
class LoyaltyTest {

    @Test
    void tierIsTheHighestThresholdReached() {
        assertThat(LoyaltyTier.forSpend(new BigDecimal("0"))).isEqualTo(LoyaltyTier.BRONZE);
        assertThat(LoyaltyTier.forSpend(new BigDecimal("499.99"))).isEqualTo(LoyaltyTier.BRONZE);
        assertThat(LoyaltyTier.forSpend(new BigDecimal("500"))).isEqualTo(LoyaltyTier.SILVER);
        assertThat(LoyaltyTier.forSpend(new BigDecimal("1999.99"))).isEqualTo(LoyaltyTier.SILVER);
        assertThat(LoyaltyTier.forSpend(new BigDecimal("2000"))).isEqualTo(LoyaltyTier.GOLD);
        assertThat(LoyaltyTier.forSpend(new BigDecimal("4999.99"))).isEqualTo(LoyaltyTier.GOLD);
        assertThat(LoyaltyTier.forSpend(new BigDecimal("5000"))).isEqualTo(LoyaltyTier.PLATINUM);
        assertThat(LoyaltyTier.forSpend(new BigDecimal("50000"))).isEqualTo(LoyaltyTier.PLATINUM);
    }

    @Test
    void missingSpendIsTreatedAsZero() {
        assertThat(LoyaltyTier.forSpend(null)).isEqualTo(LoyaltyTier.BRONZE);
    }

    @Test
    void pointsAreFlooredAtTheMultiplier() {
        ClientService service = new ClientService(null, null, null);

        assertThat(service.pointsFor(new BigDecimal("100.00"), LoyaltyTier.BRONZE)).isEqualTo(100);
        assertThat(service.pointsFor(new BigDecimal("100.00"), LoyaltyTier.SILVER)).isEqualTo(125);
        assertThat(service.pointsFor(new BigDecimal("100.00"), LoyaltyTier.GOLD)).isEqualTo(150);
        assertThat(service.pointsFor(new BigDecimal("100.00"), LoyaltyTier.PLATINUM)).isEqualTo(200);

        // 10.99 * 1.25 = 13.7375 -> 13, never rounded up in the customer's favour
        assertThat(service.pointsFor(new BigDecimal("10.99"), LoyaltyTier.SILVER)).isEqualTo(13);
        assertThat(service.pointsFor(BigDecimal.ZERO, LoyaltyTier.PLATINUM)).isZero();
    }
}
