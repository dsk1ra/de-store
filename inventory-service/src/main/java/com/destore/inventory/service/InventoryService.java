package com.destore.inventory.service;

import com.destore.dto.LowStockEvent;
import com.destore.inventory.dto.InventoryCreateRequest;
import com.destore.inventory.entity.Inventory;
import com.destore.inventory.entity.InventoryTransaction;
import com.destore.inventory.entity.TransactionType;
import com.destore.inventory.repository.InventoryRepository;
import com.destore.inventory.repository.InventoryTransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class InventoryService {

    private final InventoryRepository inventoryRepository;
    private final InventoryTransactionRepository transactionRepository;
    private final RabbitTemplate rabbitTemplate;

    @Value("${rabbitmq.exchange.low-stock}")
    private String lowStockExchange;

    @Value("${rabbitmq.routing-key.low-stock}")
    private String lowStockRoutingKey;

    @Transactional
    public Inventory createInventory(InventoryCreateRequest request) {
        if (inventoryRepository.existsByProductCode(request.getProductCode())) {
            throw new com.destore.exception.DuplicateResourceException("Inventory", request.getProductCode());
        }

        Inventory inventory = Inventory.builder()
                .productCode(request.getProductCode())
                .quantity(request.getQuantity() != null ? request.getQuantity() : 0)
                .reservedQuantity(0)
                .lowStockThreshold(request.getLowStockThreshold() != null ? request.getLowStockThreshold() : 10)
                .storeId(request.getStoreId())
                .build();

        Inventory saved = inventoryRepository.save(inventory);

        logTransaction(saved.getProductCode(), TransactionType.RESTOCK, saved.getQuantity(), 0, saved.getQuantity(), null);

        return saved;
    }

    public Inventory getInventory(String productCode) {
        return inventoryRepository.findByProductCode(productCode)
                .orElseThrow(() -> new com.destore.exception.ResourceNotFoundException("Inventory", productCode));
    }

    public List<Inventory> getAllInventory() {
        return inventoryRepository.findAll();
    }

    @Transactional
    public Inventory updateQuantity(String productCode, Integer quantity, TransactionType transactionType) {
        Inventory inventory = getInventory(productCode);
        Integer previousQuantity = inventory.getQuantity();

        inventory.setQuantity(quantity);
        Inventory updated = inventoryRepository.save(inventory);

        logTransaction(productCode, transactionType, Math.abs(quantity - previousQuantity), previousQuantity, quantity, null);

        checkLowStock(updated);

        return updated;
    }

    @Transactional
    public Inventory updateQuantity(String productCode, Integer quantity, TransactionType transactionType, Integer lowStockThreshold) {
        Inventory inventory = getInventory(productCode);
        Integer previousQuantity = inventory.getQuantity();

        if (quantity != null) {
            inventory.setQuantity(quantity);
        }

        if (lowStockThreshold != null) {
            inventory.setLowStockThreshold(lowStockThreshold >= 0 ? lowStockThreshold : inventory.getLowStockThreshold());
        }

        Inventory updated = inventoryRepository.save(inventory);

        if (quantity != null) {
            logTransaction(productCode, transactionType, Math.abs(quantity - previousQuantity), previousQuantity, quantity, null);
        }

        checkLowStock(updated);

        return updated;
    }

    @Transactional
    public Inventory deductStock(String productCode, Integer quantity) {
        Inventory inventory = getInventory(productCode);

        Integer previousQuantity = inventory.getQuantity();

        if (inventory.getQuantity() < quantity) {
            throw new IllegalArgumentException("Insufficient stock. Available: " + inventory.getQuantity());
        }

        inventory.setQuantity(previousQuantity - quantity);
        Inventory updated = inventoryRepository.save(inventory);

        logTransaction(productCode, TransactionType.SALE, quantity, previousQuantity, updated.getQuantity(), null);

        checkLowStock(updated);

        return updated;
    }

    @Transactional
    public Inventory restockInventory(String productCode, Integer quantity) {
        Inventory inventory = getInventory(productCode);

        Integer previousQuantity = inventory.getQuantity();
        inventory.setQuantity(previousQuantity + quantity);

        Inventory updated = inventoryRepository.save(inventory);

        logTransaction(productCode, TransactionType.RESTOCK, quantity, previousQuantity, updated.getQuantity(), null);

        return updated;
    }

    private void logTransaction(String productCode, TransactionType type, Integer quantity,
            Integer previousQuantity, Integer newQuantity, String referenceId) {
        InventoryTransaction transaction = InventoryTransaction.builder()
                .productCode(productCode)
                .transactionType(type)
                .quantity(quantity)
                .previousQuantity(previousQuantity)
                .newQuantity(newQuantity)
                .referenceId(referenceId)
                .build();

        transactionRepository.save(transaction);
    }

    private void checkLowStock(Inventory inventory) {
        if (inventory.getAvailableQuantity() <= inventory.getLowStockThreshold()) {
            publishLowStockEvent(inventory);
            orderFromCentral(inventory);
        }
    }

    private void publishLowStockEvent(Inventory inventory) {
        LowStockEvent event = LowStockEvent.builder()
                .productCode(inventory.getProductCode())
                .currentQuantity(inventory.getAvailableQuantity())
                .threshold(inventory.getLowStockThreshold())
                .storeId(inventory.getStoreId())
                .timestamp(LocalDateTime.now())
                .build();

        rabbitTemplate.convertAndSend(lowStockExchange, lowStockRoutingKey, event);
        log.info("Published low stock event for product: {}", inventory.getProductCode());
    }

    public void checkLowStockProducts() {
        List<Inventory> allInventory = inventoryRepository.findAll();
        for (Inventory inventory : allInventory) {
            checkLowStock(inventory);
        }
        log.info("Low stock check completed. Checked {} products", allInventory.size());
    }

    public List<Inventory> getLowStockItems(String storeId) {
        return inventoryRepository.findAll().stream()
                .filter(inventory -> {
                    boolean storeMatch = (storeId == null || storeId.isEmpty() || storeId.equals(inventory.getStoreId()));
                    boolean lowStock = inventory.getAvailableQuantity() <= inventory.getLowStockThreshold();
                    return storeMatch && lowStock;
                })
                .toList();
    }

    private void orderFromCentral(Inventory inventory) {
        log.info("Ordering product {} from central inventory. Current quantity: {}", 
                 inventory.getProductCode(), inventory.getQuantity());
        // Logic to actually order would go here (e.g. send message to central warehouse system)
        // For now, we just log it as per requirements "order from central inventory when low"
    }
}
