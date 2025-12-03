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
public class FulfilmentCommand {

    public enum Type {
        CREATE_SHIPMENT,
        CANCEL_SHIPMENT
    }

    private Type type;
    private String sagaId;
    private String orderId;
    private String customerId;
    private String storeId;
    private String deliveryAddress;
    private List<OrderLine> lines;
}
