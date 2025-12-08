package com.destore.fulfilment.listener;

import com.destore.fulfilment.service.FulfilmentService;
import com.destore.messaging.FulfilmentCommand;
import com.destore.messaging.Topics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class FulfilmentCommandListener {

    private final FulfilmentService fulfilmentService;

    @KafkaListener(topics = Topics.FULFILMENT_COMMANDS, groupId = "fulfilment-service",
            properties = {"spring.json.value.default.type=com.destore.messaging.FulfilmentCommand"})
    public void onCommand(FulfilmentCommand command) {
        log.debug("<- {} for order {}", command.getType(), command.getOrderId());
        switch (command.getType()) {
            case CREATE_SHIPMENT -> fulfilmentService.createShipment(command);
            case CANCEL_SHIPMENT -> fulfilmentService.cancelShipment(command);
        }
    }
}
