package com.destore.client.entity;

import java.math.BigDecimal;

/**
 * Tier thresholds are on lifetime spend; the multiplier is points earned per pound.
 */
public enum LoyaltyTier {

    BRONZE(BigDecimal.ZERO, new BigDecimal("1.0")),
    SILVER(new BigDecimal("500"), new BigDecimal("1.25")),
    GOLD(new BigDecimal("2000"), new BigDecimal("1.5")),
    PLATINUM(new BigDecimal("5000"), new BigDecimal("2.0"));

    private final BigDecimal threshold;
    private final BigDecimal multiplier;

    LoyaltyTier(BigDecimal threshold, BigDecimal multiplier) {
        this.threshold = threshold;
        this.multiplier = multiplier;
    }

    public BigDecimal getThreshold() {
        return threshold;
    }

    public BigDecimal getMultiplier() {
        return multiplier;
    }

    /** Highest tier whose threshold the spend has reached. */
    public static LoyaltyTier forSpend(BigDecimal totalSpend) {
        BigDecimal spend = totalSpend == null ? BigDecimal.ZERO : totalSpend;
        LoyaltyTier earned = BRONZE;
        for (LoyaltyTier tier : values()) {
            if (spend.compareTo(tier.threshold) >= 0) {
                earned = tier;
            }
        }
        return earned;
    }
}
