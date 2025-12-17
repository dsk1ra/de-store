package com.destore.client.repository;

import com.destore.client.entity.LoyaltyTransaction;
import com.destore.client.entity.TransactionType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface LoyaltyTransactionRepository extends JpaRepository<LoyaltyTransaction, Long> {

    List<LoyaltyTransaction> findByCustomerIdOrderByIdDesc(String customerId);

    Optional<LoyaltyTransaction> findByOrderIdAndTypeAndReversedFalse(String orderId, TransactionType type);
}
