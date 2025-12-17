package com.destore.client.graphql;

import com.destore.client.entity.Customer;
import com.destore.client.service.ClientService;
import lombok.RequiredArgsConstructor;
import org.springframework.graphql.data.federation.EntityMapping;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SchemaMapping;
import org.springframework.stereotype.Controller;

import java.util.List;

@Controller
@RequiredArgsConstructor
public class ClientGraphQlController {

    private final ClientService clientService;

    @QueryMapping
    public Customer customer(@Argument String customerId) {
        return clientService.getCustomer(customerId);
    }

    @QueryMapping
    public List<Customer> customers() {
        return clientService.getAllCustomers();
    }

    @EntityMapping(name = "Customer")
    public Customer customerEntity(@Argument String customerId) {
        return clientService.getCustomer(customerId);
    }

    @SchemaMapping(typeName = "Customer", field = "tier")
    public String tier(Customer customer) {
        return customer.getTier().name();
    }
}
