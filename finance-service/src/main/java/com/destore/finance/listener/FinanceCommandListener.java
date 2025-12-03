package com.destore.finance.listener;

import com.destore.finance.service.FinanceIntegrationService;
import com.destore.messaging.FinanceCommand;
import com.destore.messaging.Topics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class FinanceCommandListener {

    private final FinanceIntegrationService financeService;

    @KafkaListener(topics = Topics.FINANCE_COMMANDS, groupId = "finance-service",
            properties = {"spring.json.value.default.type=com.destore.messaging.FinanceCommand"})
    public void onCommand(FinanceCommand command) {
        log.debug("<- {} for order {}", command.getType(), command.getOrderId());
        switch (command.getType()) {
            case REQUEST_FINANCE -> financeService.requestFinanceForOrder(command);
            case CANCEL_FINANCE -> financeService.cancelFinanceForOrder(command);
        }
    }
}
