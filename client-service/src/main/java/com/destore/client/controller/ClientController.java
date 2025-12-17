package com.destore.client.controller;

import com.destore.client.dto.CustomerRequest;
import com.destore.client.entity.Customer;
import com.destore.client.entity.LoyaltyTransaction;
import com.destore.client.service.ClientService;
import com.destore.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/clients")
@RequiredArgsConstructor
public class ClientController {

    private final ClientService clientService;

    @PostMapping
    public ResponseEntity<ApiResponse<Customer>> create(@Valid @RequestBody CustomerRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success("Customer created", clientService.createCustomer(request)));
    }

    @GetMapping("/{customerId}")
    public ResponseEntity<ApiResponse<Customer>> get(@PathVariable String customerId) {
        return ResponseEntity.ok(ApiResponse.success(clientService.getCustomer(customerId)));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<Customer>>> getAll() {
        return ResponseEntity.ok(ApiResponse.success(clientService.getAllCustomers()));
    }

    @GetMapping("/{customerId}/transactions")
    public ResponseEntity<ApiResponse<List<LoyaltyTransaction>>> transactions(@PathVariable String customerId) {
        return ResponseEntity.ok(ApiResponse.success(clientService.getTransactions(customerId)));
    }
}
