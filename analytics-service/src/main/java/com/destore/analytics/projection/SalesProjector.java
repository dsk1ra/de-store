package com.destore.analytics.projection;

import com.destore.analytics.entity.ProductSalesDaily;
import com.destore.analytics.entity.StoreSalesDaily;
import com.destore.analytics.repository.ProductSalesDailyRepository;
import com.destore.analytics.repository.StoreSalesDailyRepository;
import com.destore.messaging.FulfilmentEvent;
import com.destore.messaging.OrderEvent;
import com.destore.messaging.OrderLine;
import com.destore.messaging.Topics;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Builds the reporting rollups from the same order events the rest of the system
 * consumes. Kafka retention is what makes this rebuildable: reset the group's offsets
 * and the rollups replay from the log.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SalesProjector {

    private final ProductSalesDailyRepository productSales;
    private final StoreSalesDailyRepository storeSales;

    @KafkaListener(topics = Topics.ORDER_EVENTS, groupId = "analytics-service",
            properties = {"spring.json.value.default.type=com.destore.messaging.OrderEvent"})
    @Transactional
    public void onOrderEvent(OrderEvent event) {
        LocalDate day = (event.getOccurredAt() == null ? LocalDateTime.now() : event.getOccurredAt()).toLocalDate();

        switch (event.getType()) {
            case ORDER_CONFIRMED -> {
                recordProductSales(event, day);
                StoreSalesDaily store = storeRow(day, event.getStoreId());
                store.setOrderCount(store.getOrderCount() + 1);
                store.setRevenue(store.getRevenue().add(nullToZero(event.getTotal())));
                storeSales.save(store);
            }
            case ORDER_CANCELLED -> {
                StoreSalesDaily store = storeRow(day, event.getStoreId());
                store.setCancelledCount(store.getCancelledCount() + 1);
                storeSales.save(store);
            }
            case ORDER_CREATED -> {
                // nothing is counted until the saga confirms the order
            }
        }
    }

    @KafkaListener(topics = Topics.FULFILMENT_EVENTS, groupId = "analytics-service",
            properties = {"spring.json.value.default.type=com.destore.messaging.FulfilmentEvent"})
    @Transactional
    public void onFulfilmentEvent(FulfilmentEvent event) {
        if (event.getType() != FulfilmentEvent.Type.SHIPMENT_DELIVERED) {
            return;
        }

        LocalDate day = (event.getOccurredAt() == null ? LocalDateTime.now() : event.getOccurredAt()).toLocalDate();
        StoreSalesDaily store = storeRow(day, "ALL");
        store.setDeliveredCount(store.getDeliveredCount() + 1);
        storeSales.save(store);
    }

    private void recordProductSales(OrderEvent event, LocalDate day) {
        if (event.getLines() == null) {
            return;
        }

        for (OrderLine line : event.getLines()) {
            ProductSalesDaily row = productSales
                    .findBySalesDateAndProductCode(day, line.getProductCode())
                    .orElseGet(() -> ProductSalesDaily.builder()
                            .salesDate(day)
                            .productCode(line.getProductCode())
                            .build());

            int quantity = line.getQuantity() == null ? 0 : line.getQuantity();
            BigDecimal lineRevenue = nullToZero(line.getUnitPrice()).multiply(BigDecimal.valueOf(quantity));

            row.setProductName(line.getProductName() == null ? row.getProductName() : line.getProductName());
            row.setUnitsSold(row.getUnitsSold() + quantity);
            row.setRevenue(row.getRevenue().add(lineRevenue));
            productSales.save(row);
        }
    }

    private StoreSalesDaily storeRow(LocalDate day, String storeId) {
        String store = storeId == null || storeId.isBlank() ? "UNKNOWN" : storeId;
        return storeSales.findBySalesDateAndStoreId(day, store)
                .orElseGet(() -> StoreSalesDaily.builder().salesDate(day).storeId(store).build());
    }

    private BigDecimal nullToZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
