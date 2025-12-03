package com.destore.messaging;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InventoryCommand {

    public enum Type {
        RESERVE_STOCK,
        CONFIRM_STOCK,
        RELEASE_STOCK
    }

    private Type type;
    private String sagaId;
    private String orderId;
    private String storeId;
    private List<OrderLine> lines;
}
