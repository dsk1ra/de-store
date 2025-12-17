package com.destore.client.service;

import com.destore.client.entity.*;
import com.destore.client.dto.CustomerRequest;
import com.destore.client.repository.CustomerRepository;
import com.destore.client.repository.LoyaltyTransactionRepository;
import com.destore.exception.DuplicateResourceException;
import com.destore.exception.ResourceNotFoundException;
import com.destore.messaging.ClientCommand;
import com.destore.messaging.ClientEvent;
import com.destore.messaging.Topics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class ClientService {

    private final CustomerRepository customerRepository;
    private final LoyaltyTransactionRepository transactionRepository;
    private final KafkaTemplate<String, Object> kafka;

    @Transactional
    public Customer createCustomer(CustomerRequest request) {
        if (customerRepository.existsById(request.getCustomerId())) {
            throw new DuplicateResourceException("Customer", request.getCustomerId());
        }

        Customer customer = customerRepository.save(Customer.builder()
                .customerId(request.getCustomerId())
                .name(request.getName())
                .email(request.getEmail())
                .build());

        // pricing keeps a local tier projection off this topic, so new customers
        // have to be announced even before they order anything
        publish(ClientEvent.builder()
                .type(ClientEvent.Type.TIER_CHANGED)
                .customerId(customer.getCustomerId())
                .customerName(customer.getName())
                .tier(customer.getTier().name())
                .occurredAt(LocalDateTime.now())
                .build());

        log.info("Created customer {}", customer.getCustomerId());
        return customer;
    }

    public Customer getCustomer(String customerId) {
        return customerRepository.findById(customerId)
                .orElseThrow(() -> new ResourceNotFoundException("Customer", customerId));
    }

    public List<Customer> getAllCustomers() {
        return customerRepository.findAll();
    }

    public List<LoyaltyTransaction> getTransactions(String customerId) {
        return transactionRepository.findByCustomerIdOrderByIdDesc(customerId);
    }

    // ---------------------------------------------------------------- saga steps

    /** Saga step 5. An unknown customer fails the step and the order compensates. */
    @Transactional
    public void awardPoints(ClientCommand command) {
        Optional<Customer> found = customerRepository.findById(command.getCustomerId());
        if (found.isEmpty()) {
            log.warn("Cannot award points, unknown customer {}", command.getCustomerId());
            publish(ClientEvent.builder()
                    .type(ClientEvent.Type.POINTS_FAILED)
                    .sagaId(command.getSagaId())
                    .orderId(command.getOrderId())
                    .customerId(command.getCustomerId())
                    .reason("Unknown customer: " + command.getCustomerId())
                    .occurredAt(LocalDateTime.now())
                    .build());
            return;
        }

        Customer customer = found.get();
        LoyaltyTier previousTier = customer.getTier();
        BigDecimal amount = command.getAmount() == null ? BigDecimal.ZERO : command.getAmount();
        int points = pointsFor(amount, previousTier);

        customer.setPoints(customer.getPoints() + points);
        customer.setTotalSpend(customer.getTotalSpend().add(amount));
        customer.setTier(LoyaltyTier.forSpend(customer.getTotalSpend()));
        customerRepository.save(customer);

        transactionRepository.save(LoyaltyTransaction.builder()
                .customerId(customer.getCustomerId())
                .orderId(command.getOrderId())
                .points(points)
                .orderAmount(amount)
                .type(TransactionType.AWARD)
                .build());

        publish(ClientEvent.builder()
                .type(ClientEvent.Type.POINTS_AWARDED)
                .sagaId(command.getSagaId())
                .orderId(command.getOrderId())
                .customerId(customer.getCustomerId())
                .customerName(customer.getName())
                .points(points)
                .tier(customer.getTier().name())
                .occurredAt(LocalDateTime.now())
                .build());

        if (customer.getTier() != previousTier) {
            log.info("Customer {} moved {} -> {}", customer.getCustomerId(), previousTier, customer.getTier());
            publish(ClientEvent.builder()
                    .type(ClientEvent.Type.TIER_CHANGED)
                    .customerId(customer.getCustomerId())
                    .customerName(customer.getName())
                    .tier(customer.getTier().name())
                    .previousTier(previousTier.name())
                    .occurredAt(LocalDateTime.now())
                    .build());
        }
    }

    /**
     * Compensation for step 5. Always acknowledges — including when there is nothing to
     * reverse — otherwise the saga waits on a reply that will never come.
     */
    @Transactional
    public void reversePoints(ClientCommand command) {
        Optional<LoyaltyTransaction> award = transactionRepository
                .findByOrderIdAndTypeAndReversedFalse(command.getOrderId(), TransactionType.AWARD);

        int reversed = 0;
        String tier = null;

        if (award.isPresent()) {
            LoyaltyTransaction transaction = award.get();
            transaction.setReversed(true);
            transactionRepository.save(transaction);

            Customer customer = customerRepository.findById(transaction.getCustomerId()).orElse(null);
            if (customer != null) {
                customer.setPoints(Math.max(0, customer.getPoints() - transaction.getPoints()));
                BigDecimal spend = customer.getTotalSpend().subtract(
                        transaction.getOrderAmount() == null ? BigDecimal.ZERO : transaction.getOrderAmount());
                customer.setTotalSpend(spend.max(BigDecimal.ZERO));
                customer.setTier(LoyaltyTier.forSpend(customer.getTotalSpend()));
                customerRepository.save(customer);
                tier = customer.getTier().name();
            }

            transactionRepository.save(LoyaltyTransaction.builder()
                    .customerId(transaction.getCustomerId())
                    .orderId(command.getOrderId())
                    .points(-transaction.getPoints())
                    .orderAmount(transaction.getOrderAmount())
                    .type(TransactionType.REVERSAL)
                    .reversed(true)
                    .build());

            reversed = transaction.getPoints();
            log.info("Reversed {} points for order {}", reversed, command.getOrderId());
        }

        publish(ClientEvent.builder()
                .type(ClientEvent.Type.POINTS_REVERSED)
                .sagaId(command.getSagaId())
                .orderId(command.getOrderId())
                .customerId(command.getCustomerId())
                .points(reversed)
                .tier(tier)
                .occurredAt(LocalDateTime.now())
                .build());
    }

    /** Points are earned at the tier held when the order was placed. */
    int pointsFor(BigDecimal amount, LoyaltyTier tier) {
        return amount.multiply(tier.getMultiplier())
                .setScale(0, RoundingMode.FLOOR)
                .intValue();
    }

    private void publish(ClientEvent event) {
        kafka.send(Topics.CLIENT_EVENTS, event.getCustomerId(), event);
    }
}
