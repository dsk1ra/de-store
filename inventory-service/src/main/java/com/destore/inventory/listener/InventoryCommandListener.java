package com.destore.inventory.listener;

import com.destore.inventory.service.InventoryService;
import com.destore.messaging.InventoryCommand;
import com.destore.messaging.Topics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class InventoryCommandListener {

    private final InventoryService inventoryService;

    @KafkaListener(topics = Topics.INVENTORY_COMMANDS, groupId = "inventory-service",
            properties = {"spring.json.value.default.type=com.destore.messaging.InventoryCommand"})
    public void onCommand(InventoryCommand command) {
        log.debug("<- {} for order {}", command.getType(), command.getOrderId());
        switch (command.getType()) {
            case RESERVE_STOCK -> inventoryService.reserveForOrder(command);
            case CONFIRM_STOCK -> inventoryService.confirmForOrder(command);
            case RELEASE_STOCK -> inventoryService.releaseForOrder(command);
        }
    }
}
