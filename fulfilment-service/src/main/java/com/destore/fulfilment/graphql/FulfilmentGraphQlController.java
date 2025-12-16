package com.destore.fulfilment.graphql;

import com.destore.fulfilment.entity.Shipment;
import com.destore.fulfilment.repository.ShipmentRepository;
import com.destore.fulfilment.service.FulfilmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.graphql.data.federation.EntityMapping;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;

import java.time.LocalDateTime;
import java.util.List;

@Controller
@RequiredArgsConstructor
public class FulfilmentGraphQlController {

    private final FulfilmentService fulfilmentService;
    private final ShipmentRepository shipmentRepository;

    @QueryMapping
    public Shipment shipment(@Argument String shipmentId) {
        return fulfilmentService.getShipment(shipmentId);
    }

    @QueryMapping
    public List<Shipment> shipments() {
        return fulfilmentService.getAllShipments();
    }

    @QueryMapping
    public Shipment shipmentForOrder(@Argument String orderId) {
        return shipmentRepository.findByOrderId(orderId).orElse(null);
    }

    @EntityMapping(name = "Order")
    public OrderRef order(@Argument String orderId) {
        return new OrderRef(orderId);
    }

    @EntityMapping(name = "Shipment")
    public Shipment shipmentEntity(@Argument String shipmentId) {
        return fulfilmentService.getShipment(shipmentId);
    }

    /** An order with no shipment yet resolves to null rather than an error. */
    @SchemaMapping(typeName = "Order", field = "shipment")
    public Shipment shipmentOf(OrderRef order) {
        return shipmentRepository.findByOrderId(order.orderId()).orElse(null);
    }

    @SchemaMapping(typeName = "Shipment", field = "status")
    public String status(Shipment shipment) {
        return shipment.getStatus().name();
    }

    @SchemaMapping(typeName = "Shipment", field = "createdAt")
    public String createdAt(Shipment shipment) {
        return text(shipment.getCreatedAt());
    }

    @SchemaMapping(typeName = "Shipment", field = "dispatchedAt")
    public String dispatchedAt(Shipment shipment) {
        return text(shipment.getDispatchedAt());
    }

    @SchemaMapping(typeName = "Shipment", field = "deliveredAt")
    public String deliveredAt(Shipment shipment) {
        return text(shipment.getDeliveredAt());
    }

    private String text(LocalDateTime value) {
        return value == null ? null : value.toString();
    }

    public record OrderRef(String orderId) {
    }
}
