package com.destore.fulfilment.service;

import com.destore.exception.ResourceNotFoundException;
import com.destore.fulfilment.entity.Shipment;
import com.destore.fulfilment.entity.ShipmentStatus;
import com.destore.fulfilment.repository.ShipmentRepository;
import com.destore.messaging.FulfilmentCommand;
import com.destore.messaging.FulfilmentEvent;
import com.destore.messaging.OrderLine;
import com.destore.messaging.Topics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class FulfilmentService {

    private final ShipmentRepository shipmentRepository;
    private final KafkaTemplate<String, Object> kafka;

    @Value("${fulfilment.carrier:DE-Store Logistics}")
    private String carrier;

    /** Saga step 6. No delivery address means nothing can be shipped. */
    @Transactional
    public void createShipment(FulfilmentCommand command) {
        if (command.getDeliveryAddress() == null || command.getDeliveryAddress().isBlank()) {
            publish(FulfilmentEvent.builder()
                    .type(FulfilmentEvent.Type.SHIPMENT_FAILED)
                    .sagaId(command.getSagaId())
                    .orderId(command.getOrderId())
                    .reason("No delivery address on order " + command.getOrderId())
                    .occurredAt(LocalDateTime.now())
                    .build());
            return;
        }

        // a redelivered command must not create a second shipment
        Optional<Shipment> existing = shipmentRepository.findByOrderId(command.getOrderId());
        Shipment shipment = existing.orElseGet(() -> shipmentRepository.save(Shipment.builder()
                .shipmentId(UUID.randomUUID().toString())
                .orderId(command.getOrderId())
                .customerId(command.getCustomerId())
                .storeId(command.getStoreId())
                .deliveryAddress(command.getDeliveryAddress())
                .carrier(carrier)
                .trackingReference(trackingReference())
                .status(ShipmentStatus.CREATED)
                .itemCount(countItems(command.getLines()))
                .build()));

        publish(FulfilmentEvent.builder()
                .type(FulfilmentEvent.Type.SHIPMENT_CREATED)
                .sagaId(command.getSagaId())
                .orderId(shipment.getOrderId())
                .shipmentId(shipment.getShipmentId())
                .carrier(shipment.getCarrier())
                .trackingReference(shipment.getTrackingReference())
                .occurredAt(LocalDateTime.now())
                .build());

        log.info("Created shipment {} for order {}", shipment.getShipmentId(), shipment.getOrderId());
    }

    /** Compensation for step 6. Acknowledges even when there is no shipment to cancel. */
    @Transactional
    public void cancelShipment(FulfilmentCommand command) {
        Optional<Shipment> found = shipmentRepository.findByOrderId(command.getOrderId());
        String shipmentId = null;

        if (found.isPresent()) {
            Shipment shipment = found.get();
            shipment.setStatus(ShipmentStatus.CANCELLED);
            shipment.setCancelledAt(LocalDateTime.now());
            shipmentRepository.save(shipment);
            shipmentId = shipment.getShipmentId();
            log.info("Cancelled shipment {} for order {}", shipmentId, command.getOrderId());
        }

        publish(FulfilmentEvent.builder()
                .type(FulfilmentEvent.Type.SHIPMENT_CANCELLED)
                .sagaId(command.getSagaId())
                .orderId(command.getOrderId())
                .shipmentId(shipmentId)
                .occurredAt(LocalDateTime.now())
                .build());
    }

    @Transactional
    public void markDispatched(Shipment shipment) {
        shipment.setStatus(ShipmentStatus.DISPATCHED);
        shipment.setDispatchedAt(LocalDateTime.now());
        shipmentRepository.save(shipment);
        publish(lifecycleEvent(FulfilmentEvent.Type.SHIPMENT_DISPATCHED, shipment));
    }

    @Transactional
    public void markDelivered(Shipment shipment) {
        shipment.setStatus(ShipmentStatus.DELIVERED);
        shipment.setDeliveredAt(LocalDateTime.now());
        shipmentRepository.save(shipment);
        publish(lifecycleEvent(FulfilmentEvent.Type.SHIPMENT_DELIVERED, shipment));
    }

    public Shipment getShipment(String shipmentId) {
        return shipmentRepository.findById(shipmentId)
                .orElseThrow(() -> new ResourceNotFoundException("Shipment", shipmentId));
    }

    public Shipment getShipmentForOrder(String orderId) {
        return shipmentRepository.findByOrderId(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Shipment for order", orderId));
    }

    public List<Shipment> getAllShipments() {
        return shipmentRepository.findAll();
    }

    private FulfilmentEvent lifecycleEvent(FulfilmentEvent.Type type, Shipment shipment) {
        return FulfilmentEvent.builder()
                .type(type)
                .orderId(shipment.getOrderId())
                .shipmentId(shipment.getShipmentId())
                .carrier(shipment.getCarrier())
                .trackingReference(shipment.getTrackingReference())
                .occurredAt(LocalDateTime.now())
                .build();
    }

    private int countItems(List<OrderLine> lines) {
        if (lines == null) {
            return 0;
        }
        return lines.stream().mapToInt(line -> line.getQuantity() == null ? 0 : line.getQuantity()).sum();
    }

    private String trackingReference() {
        return "DE" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }

    private void publish(FulfilmentEvent event) {
        kafka.send(Topics.FULFILMENT_EVENTS, event.getOrderId(), event);
    }
}
