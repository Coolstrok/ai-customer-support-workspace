package com.aisupport.workspace.customer;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    /** {@code email} must already be normalized (see {@code EmailAddresses.normalize}). */
    boolean existsByEmail(String email);
}
