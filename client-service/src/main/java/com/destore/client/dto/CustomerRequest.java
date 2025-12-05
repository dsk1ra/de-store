package com.destore.client.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CustomerRequest {

    @NotBlank(message = "customerId is required")
    private String customerId;

    @NotBlank(message = "name is required")
    private String name;

    @Email(message = "email must be valid")
    private String email;
}
