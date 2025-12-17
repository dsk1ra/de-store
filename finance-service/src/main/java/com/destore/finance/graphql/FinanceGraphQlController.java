package com.destore.finance.graphql;

import com.destore.finance.entity.FinanceRequest;
import com.destore.finance.entity.RequestStatus;
import com.destore.finance.repository.FinanceRequestRepository;
import com.destore.finance.service.FinanceIntegrationService;
import lombok.RequiredArgsConstructor;
import org.springframework.graphql.data.federation.EntityMapping;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;

import java.util.List;

@Controller
@RequiredArgsConstructor
public class FinanceGraphQlController {

    private final FinanceIntegrationService financeService;
    private final FinanceRequestRepository financeRequestRepository;

    @QueryMapping
    public FinanceRequest financeRequest(@Argument String requestId) {
        return financeService.getFinanceRequest(requestId);
    }

    @QueryMapping
    public List<FinanceRequest> financeRequests(@Argument String status) {
        if (status == null || status.isBlank()) {
            return financeService.getAllRequests();
        }
        return financeService.getRequestsByStatus(RequestStatus.valueOf(status.toUpperCase()));
    }

    @EntityMapping(name = "Order")
    public OrderRef order(@Argument String orderId) {
        return new OrderRef(orderId);
    }

    /** Card orders never raise a finance request, so null is the normal answer. */
    @SchemaMapping(typeName = "Order", field = "financeRequest")
    public FinanceRequest financeRequestOf(OrderRef order) {
        return financeRequestRepository.findByOrderId(order.orderId()).orElse(null);
    }

    @SchemaMapping(typeName = "FinanceRequest", field = "status")
    public String status(FinanceRequest request) {
        return request.getStatus().name();
    }

    @SchemaMapping(typeName = "FinanceRequest", field = "createdAt")
    public String createdAt(FinanceRequest request) {
        return request.getCreatedAt().toString();
    }

    /** Just the key of an Order owned elsewhere in the graph. */
    public record OrderRef(String orderId) {
    }
}
