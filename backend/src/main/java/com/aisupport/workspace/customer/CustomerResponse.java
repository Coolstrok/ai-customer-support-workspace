package com.aisupport.workspace.customer;

import java.time.Instant;

public record CustomerResponse(Long id, String name, String email, String company, String phone,
                               Instant createdAt, Instant updatedAt) {

    public static CustomerResponse from(Customer customer) {
        return new CustomerResponse(customer.getId(), customer.getName(), customer.getEmail(), customer.getCompany(),
                customer.getPhone(), customer.getCreatedAt(), customer.getUpdatedAt());
    }
}
