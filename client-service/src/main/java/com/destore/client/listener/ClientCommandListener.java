package com.destore.client.listener;

import com.destore.client.service.ClientService;
import com.destore.messaging.ClientCommand;
import com.destore.messaging.Topics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class ClientCommandListener {

    private final ClientService clientService;

    @KafkaListener(topics = Topics.CLIENT_COMMANDS, groupId = "client-service",
            properties = {"spring.json.value.default.type=com.destore.messaging.ClientCommand"})
    public void onCommand(ClientCommand command) {
        log.debug("<- {} for order {}", command.getType(), command.getOrderId());
        switch (command.getType()) {
            case AWARD_POINTS -> clientService.awardPoints(command);
            case REVERSE_POINTS -> clientService.reversePoints(command);
        }
    }
}
