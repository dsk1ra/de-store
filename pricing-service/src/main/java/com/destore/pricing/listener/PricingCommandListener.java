package com.destore.pricing.listener;

import com.destore.messaging.PricingCommand;
import com.destore.messaging.Topics;
import com.destore.pricing.service.PricingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class PricingCommandListener {

    private final PricingService pricingService;

    @KafkaListener(topics = Topics.PRICING_COMMANDS, groupId = "pricing-service",
            properties = {"spring.json.value.default.type=com.destore.messaging.PricingCommand"})
    public void onCommand(PricingCommand command) {
        log.debug("<- {} for order {}", command.getType(), command.getOrderId());
        if (command.getType() == PricingCommand.Type.QUOTE_PRICE) {
            pricingService.quoteForOrder(command);
        }
    }
}
