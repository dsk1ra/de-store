package com.destore.order.entity;

/**
 * Forward steps of the PLACE_ORDER saga, in execution order. Steps whose
 * compensation is a no-op simply have nothing to undo.
 */
public enum SagaStep {
    QUOTE_PRICE,
    RESERVE_STOCK,
    FINANCE_APPROVAL,
    CONFIRM_STOCK,
    AWARD_POINTS,
    CREATE_SHIPMENT
}
