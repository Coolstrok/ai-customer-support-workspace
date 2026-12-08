package com.aisupport.workspace.customer;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    /** {@code email} must already be normalized. */
    boolean existsByEmail(String email);

    /**
     * Search by name, email or company (FR-CUS-3).
     *
     * @param pattern from {@code LikePatterns.contains}, or {@code null} for no filter
     */
    @Query("""
            select c from Customer c
            where :pattern is null
               or lower(c.name) like :pattern escape '\\'
               or c.email like :pattern escape '\\'
               or lower(c.company) like :pattern escape '\\'""")
    Page<Customer> search(@Param("pattern") String pattern, Pageable pageable);
}
