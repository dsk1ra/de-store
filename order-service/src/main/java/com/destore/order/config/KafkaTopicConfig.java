package com.destore.order.config;

import com.destore.messaging.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Order service owns topic creation for the whole saga: brokers get the topics
 * whether or not the consuming service has started yet.
 */
@Configuration
public class KafkaTopicConfig {

    private static final int PARTITIONS = 3;
    private static final short REPLICAS = 1;

    private NewTopic topic(String name) {
        return TopicBuilder.name(name).partitions(PARTITIONS).replicas(REPLICAS).build();
    }

    @Bean
    public NewTopic orderEvents() {
        return topic(Topics.ORDER_EVENTS);
    }

    @Bean
    public NewTopic inventoryCommands() {
        return topic(Topics.INVENTORY_COMMANDS);
    }

    @Bean
    public NewTopic inventoryEvents() {
        return topic(Topics.INVENTORY_EVENTS);
    }

    @Bean
    public NewTopic pricingCommands() {
        return topic(Topics.PRICING_COMMANDS);
    }

    @Bean
    public NewTopic pricingEvents() {
        return topic(Topics.PRICING_EVENTS);
    }

    @Bean
    public NewTopic financeCommands() {
        return topic(Topics.FINANCE_COMMANDS);
    }

    @Bean
    public NewTopic financeEvents() {
        return topic(Topics.FINANCE_EVENTS);
    }

    @Bean
    public NewTopic clientCommands() {
        return topic(Topics.CLIENT_COMMANDS);
    }

    @Bean
    public NewTopic clientEvents() {
        return topic(Topics.CLIENT_EVENTS);
    }

    @Bean
    public NewTopic fulfilmentCommands() {
        return topic(Topics.FULFILMENT_COMMANDS);
    }

    @Bean
    public NewTopic fulfilmentEvents() {
        return topic(Topics.FULFILMENT_EVENTS);
    }
}
