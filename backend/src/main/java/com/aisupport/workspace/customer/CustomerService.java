package com.aisupport.workspace.customer;

import com.aisupport.workspace.common.EmailAddresses;
import com.aisupport.workspace.common.LikePatterns;
import com.aisupport.workspace.common.error.ConflictException;
import com.aisupport.workspace.common.error.ResourceNotFoundException;
import com.aisupport.workspace.common.paging.PageResponse;
import com.aisupport.workspace.common.paging.SortAllowlist;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Customer records (FR-CUS-1..3). Both roles may manage customers; emails are unique case-insensitively. */
@Service
@Transactional
public class CustomerService {

    static final SortAllowlist SORTS = SortAllowlist.of(Sort.by(Sort.Direction.ASC, "name"),
            "name", "email", "company", "createdAt");

    private static final String DUPLICATE = "A customer with this email already exists";

    private final CustomerRepository customers;

    public CustomerService(CustomerRepository customers) {
        this.customers = customers;
    }

    @Transactional(readOnly = true)
    public PageResponse<CustomerResponse> search(String query, Pageable pageable) {
        return PageResponse.from(customers.search(LikePatterns.contains(query), SORTS.sanitize(pageable)),
                CustomerResponse::from);
    }

    @Transactional(readOnly = true)
    public CustomerResponse get(Long id) {
        return CustomerResponse.from(find(id));
    }

    public CustomerResponse create(CustomerRequest request) {
        String email = EmailAddresses.normalize(request.email());
        if (customers.existsByEmail(email)) {
            throw new ConflictException(DUPLICATE);
        }
        Customer customer = new Customer(request.name().strip(), email);
        apply(customer, request);
        return CustomerResponse.from(customers.save(customer));
    }

    public CustomerResponse update(Long id, CustomerRequest request) {
        Customer customer = find(id);
        String email = EmailAddresses.normalize(request.email());
        if (!email.equals(customer.getEmail()) && customers.existsByEmail(email)) {
            throw new ConflictException(DUPLICATE);
        }
        customer.setName(request.name().strip());
        customer.setEmail(email);
        apply(customer, request);
        return CustomerResponse.from(customer);
    }

    /** Used by other modules (tickets) that need the entity. */
    @Transactional(readOnly = true)
    public Customer find(Long id) {
        return customers.findById(id).orElseThrow(() -> new ResourceNotFoundException("Customer", id));
    }

    private static void apply(Customer customer, CustomerRequest request) {
        customer.setCompany(blankToNull(request.company()));
        customer.setPhone(blankToNull(request.phone()));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
