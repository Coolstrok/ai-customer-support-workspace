package com.aisupport.workspace.customer;

import com.aisupport.workspace.common.EmailAddresses;
import com.aisupport.workspace.common.UpdatableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.util.Objects;

/** An end customer. Customers have no login; agents enter their messages (decision D-4). */
@Entity
@Table(name = "customers")
public class Customer extends UpdatableEntity {

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, length = 255)
    private String email;

    @Column(length = 120)
    private String company;

    @Column(length = 40)
    private String phone;

    protected Customer() {
        // for JPA
    }

    public Customer(String name, String email) {
        setName(name);
        setEmail(email);
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = Objects.requireNonNull(name, "name");
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = EmailAddresses.normalize(email);
    }

    public String getCompany() {
        return company;
    }

    public void setCompany(String company) {
        this.company = company;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }
}
