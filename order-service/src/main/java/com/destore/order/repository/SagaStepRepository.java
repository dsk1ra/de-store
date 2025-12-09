package com.destore.order.repository;

import com.destore.order.entity.SagaStepRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SagaStepRepository extends JpaRepository<SagaStepRecord, Long> {
    List<SagaStepRecord> findBySagaIdOrderByIdAsc(String sagaId);
}
