package com.destore.pricing.projection;

import com.destore.messaging.ClientEvent;
import com.destore.messaging.Topics;
import com.destore.pricing.entity.CustomerTierView;
import com.destore.pricing.repository.CustomerTierViewRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Component
@RequiredArgsConstructor
@Slf4j
public class CustomerTierProjector {

    private final CustomerTierViewRepository tiers;

    @KafkaListener(topics = Topics.CLIENT_EVENTS, groupId = "pricing-service",
            properties = {"spring.json.value.default.type=com.destore.messaging.ClientEvent"})
    @Transactional
    public void onClientEvent(ClientEvent event) {
        if (event.getTier() == null || event.getCustomerId() == null) {
            return;
        }

        CustomerTierView view = tiers.findById(event.getCustomerId())
                .orElseGet(() -> CustomerTierView.builder().customerId(event.getCustomerId()).build());

        view.setTier(event.getTier());
        view.setUpdatedAt(LocalDateTime.now());
        if (event.getCustomerName() != null) {
            view.setCustomerName(event.getCustomerName());
        }
        tiers.save(view);

        log.debug("Tier projection: {} is {}", event.getCustomerId(), event.getTier());
    }
}
