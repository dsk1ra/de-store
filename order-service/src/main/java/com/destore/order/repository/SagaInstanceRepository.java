package com.destore.order.repository;

import com.destore.order.entity.SagaInstance;
import com.destore.order.entity.SagaStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface SagaInstanceRepository extends JpaRepository<SagaInstance, String> {

    Optional<SagaInstance> findByOrderId(String orderId);

    List<SagaInstance> findByStatusAndLastStepAtBefore(SagaStatus status, LocalDateTime cutoff);

    /**
     * Replies arrive on five topics and therefore five listener threads; without the row
     * lock two of them can read the same saga and both write, losing a step transition or
     * a compensation counter decrement.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SagaInstance s where s.sagaId = :sagaId")
    Optional<SagaInstance> findBySagaIdForUpdate(@Param("sagaId") String sagaId);
}
