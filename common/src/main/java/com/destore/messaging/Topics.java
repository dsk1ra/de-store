package com.destore.messaging;

/**
 * Kafka topic names. Commands are addressed to a single service, events are broadcast
 * to whoever subscribes. Keys are always the aggregate id so per-aggregate ordering holds.
 */
public final class Topics {

    private Topics() {
    }

    public static final String ORDER_EVENTS = "order.events";

    public static final String INVENTORY_COMMANDS = "inventory.commands";
    public static final String INVENTORY_EVENTS = "inventory.events";

    public static final String PRICING_COMMANDS = "pricing.commands";
    public static final String PRICING_EVENTS = "pricing.events";

    public static final String FINANCE_COMMANDS = "finance.commands";
    public static final String FINANCE_EVENTS = "finance.events";

    public static final String CLIENT_COMMANDS = "client.commands";
    public static final String CLIENT_EVENTS = "client.events";

    public static final String FULFILMENT_COMMANDS = "fulfilment.commands";
    public static final String FULFILMENT_EVENTS = "fulfilment.events";
}
