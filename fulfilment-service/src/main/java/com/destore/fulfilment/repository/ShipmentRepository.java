package com.destore.fulfilment.repository;

import com.destore.fulfilment.entity.Shipment;
import com.destore.fulfilment.entity.ShipmentStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ShipmentRepository extends JpaRepository<Shipment, String> {

    Optional<Shipment> findByOrderId(String orderId);

    List<Shipment> findByStatus(ShipmentStatus status);

    List<Shipment> findByStatusAndCreatedAtBefore(ShipmentStatus status, LocalDateTime cutoff);

    List<Shipment> findByStatusAndDispatchedAtBefore(ShipmentStatus status, LocalDateTime cutoff);
}
