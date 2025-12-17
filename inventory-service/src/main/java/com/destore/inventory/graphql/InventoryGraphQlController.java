package com.destore.inventory.graphql;

import com.destore.inventory.entity.Inventory;
import com.destore.inventory.service.InventoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.graphql.data.federation.EntityMapping;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;

import java.util.List;

@Controller
@RequiredArgsConstructor
public class InventoryGraphQlController {

    private final InventoryService inventoryService;

    @QueryMapping
    public Inventory inventory(@Argument String productCode) {
        return inventoryService.getInventory(productCode);
    }

    @QueryMapping
    public List<Inventory> lowStockProducts(@Argument String storeId) {
        return inventoryService.getLowStockItems(storeId);
    }

    @EntityMapping(name = "Product")
    public Inventory product(@Argument String productCode) {
        return inventoryService.getInventory(productCode);
    }

    @SchemaMapping(typeName = "Product", field = "lowStock")
    public boolean lowStock(Inventory inventory) {
        return inventory.getAvailableQuantity() <= inventory.getLowStockThreshold();
    }
}
