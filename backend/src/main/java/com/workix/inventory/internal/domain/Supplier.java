package com.workix.inventory.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * Where spare parts are bought (US-09.3). Suppliers are deactivated, never deleted: a deactivated one stays on its
 * parts and past orders, but nothing new can be ordered from it.
 */
@Entity
@Table(name = "supplier")
public class Supplier extends OrganizationOwnedEntity {

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "contact_name", length = 200)
    private String contactName;

    @Column(name = "email", length = 254)
    private String email;

    @Column(name = "phone", length = 50)
    private String phone;

    @Column(name = "address", length = 500)
    private String address;

    @Column(name = "notes", length = 1000)
    private String notes;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    protected Supplier() {
    }

    public Supplier(SupplierDetails details) {
        change(details);
    }

    public void change(SupplierDetails details) {
        name = details.name();
        contactName = details.contactName();
        email = details.email();
        phone = details.phone();
        address = details.address();
        notes = details.notes();
    }

    public SupplierDetails details() {
        return new SupplierDetails(name, contactName, email, phone, address, notes);
    }

    public void deactivate() {
        active = false;
    }

    public void activate() {
        active = true;
    }

    public String getName() {
        return name;
    }

    public String getContactName() {
        return contactName;
    }

    public String getEmail() {
        return email;
    }

    public String getPhone() {
        return phone;
    }

    public String getAddress() {
        return address;
    }

    public String getNotes() {
        return notes;
    }

    public boolean isActive() {
        return active;
    }
}
