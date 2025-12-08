package com.destore.fulfilment.scheduler;

import com.destore.fulfilment.entity.Shipment;
import com.destore.fulfilment.entity.ShipmentStatus;
import com.destore.fulfilment.repository.ShipmentRepository;
import com.destore.fulfilment.service.FulfilmentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * Stands in for a warehouse and a courier: created shipments are dispatched and
 * dispatched ones are delivered after configurable delays, so the order read model
 * shows a real lifecycle rather than a single terminal state.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ShipmentLifecycleScheduler {

    private final ShipmentRepository shipmentRepository;
    private final FulfilmentService fulfilmentService;

    @Value("${fulfilment.dispatch-after-seconds:15}")
    private long dispatchAfterSeconds;

    @Value("${fulfilment.deliver-after-seconds:30}")
    private long deliverAfterSeconds;

    @Scheduled(fixedDelayString = "${fulfilment.sweep-ms:5000}")
    public void advanceShipments() {
        LocalDateTime dispatchCutoff = LocalDateTime.now().minusSeconds(dispatchAfterSeconds);
        for (Shipment shipment : shipmentRepository.findByStatusAndCreatedAtBefore(ShipmentStatus.CREATED, dispatchCutoff)) {
            fulfilmentService.markDispatched(shipment);
        }

        LocalDateTime deliveryCutoff = LocalDateTime.now().minusSeconds(deliverAfterSeconds);
        for (Shipment shipment : shipmentRepository.findByStatusAndDispatchedAtBefore(ShipmentStatus.DISPATCHED, deliveryCutoff)) {
            fulfilmentService.markDelivered(shipment);
        }
    }
}
