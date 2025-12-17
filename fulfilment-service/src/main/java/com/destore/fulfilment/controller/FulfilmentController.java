package com.destore.fulfilment.controller;

import com.destore.dto.ApiResponse;
import com.destore.fulfilment.entity.Shipment;
import com.destore.fulfilment.service.FulfilmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/fulfilment")
@RequiredArgsConstructor
public class FulfilmentController {

    private final FulfilmentService fulfilmentService;

    @GetMapping("/shipments")
    public ResponseEntity<ApiResponse<List<Shipment>>> getAll() {
        return ResponseEntity.ok(ApiResponse.success(fulfilmentService.getAllShipments()));
    }

    @GetMapping("/shipments/{shipmentId}")
    public ResponseEntity<ApiResponse<Shipment>> get(@PathVariable String shipmentId) {
        return ResponseEntity.ok(ApiResponse.success(fulfilmentService.getShipment(shipmentId)));
    }

    @GetMapping("/orders/{orderId}/shipment")
    public ResponseEntity<ApiResponse<Shipment>> getForOrder(@PathVariable String orderId) {
        return ResponseEntity.ok(ApiResponse.success(fulfilmentService.getShipmentForOrder(orderId)));
    }
}
