package com.destore.inventory.messaging;

import com.destore.messaging.InventoryEvent;
import com.destore.messaging.Topics;
import com.destore.inventory.entity.Inventory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * Publishes low stock to Kafka in parallel with the existing RabbitMQ exchange, so the
 * two brokers can be compared on the same event under the same load.
 *
 * <p>Both paths are live while we measure. Whichever we keep, this class goes: the
 * survivor gets published from the service itself rather than from a shim.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class KafkaLowStockPublisher {

    private final KafkaTemplate<String, Object> kafka;

    @Value("${inventory.kafka.enabled:true}")
    private boolean enabled;

    public void publish(Inventory inventory) {
        if (!enabled) {
            return;
        }

        InventoryEvent event = InventoryEvent.builder()
                .type(InventoryEvent.Type.LOW_STOCK)
                .productCode(inventory.getProductCode())
                .storeId(inventory.getStoreId())
                .quantity(inventory.getAvailableQuantity())
                .threshold(inventory.getLowStockThreshold())
                .occurredAt(LocalDateTime.now())
                .build();

        kafka.send(Topics.INVENTORY_EVENTS, inventory.getProductCode(), event);
        log.debug("Published low stock for {} to kafka", inventory.getProductCode());
    }
}
