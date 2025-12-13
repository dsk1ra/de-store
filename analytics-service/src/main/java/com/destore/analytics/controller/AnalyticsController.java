package com.destore.analytics.controller;

import com.destore.analytics.dto.ProductSalesSummary;
import com.destore.analytics.entity.ProductSalesDaily;
import com.destore.analytics.entity.StoreSalesDaily;
import com.destore.analytics.service.AnalyticsService;
import com.destore.dto.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/analytics")
@RequiredArgsConstructor
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    @GetMapping("/top-sellers")
    public ResponseEntity<ApiResponse<List<ProductSalesSummary>>> topSellers(
            @RequestParam(defaultValue = "10") int limit) {
        return ResponseEntity.ok(ApiResponse.success(analyticsService.topSellers(limit)));
    }

    @GetMapping("/products/{productCode}")
    public ResponseEntity<ApiResponse<List<ProductSalesDaily>>> productHistory(@PathVariable String productCode) {
        return ResponseEntity.ok(ApiResponse.success(analyticsService.productHistory(productCode)));
    }

    @GetMapping("/stores")
    public ResponseEntity<ApiResponse<List<StoreSalesDaily>>> stores(
            @RequestParam(required = false) String storeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(ApiResponse.success(analyticsService.storePerformance(storeId, from, to)));
    }
}
