package com.workix.organization.internal.domain;

import com.workix.shared.tenant.OrganizationOwnedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * A registered organization's factory details. There is exactly one per organization; its
 * {@link #getOrganizationId() organization id} is the organization's id.
 */
@Entity
@Table(name = "organization")
public class Organization extends OrganizationOwnedEntity {

    @Column(name = "name", nullable = false, length = 200)
    private String name;

    @Column(name = "address", length = 500)
    private String address;

    @Column(name = "city", length = 100)
    private String city;

    @Column(name = "country", length = 100)
    private String country;

    @Column(name = "contact_email", length = 254)
    private String contactEmail;

    @Column(name = "contact_phone", length = 50)
    private String contactPhone;

    protected Organization() {
    }

    public Organization(FactoryDetails details) {
        changeDetails(details);
    }

    public void changeDetails(FactoryDetails details) {
        FactoryDetails normalized = details.normalized();
        this.name = normalized.name();
        this.address = normalized.address();
        this.city = normalized.city();
        this.country = normalized.country();
        this.contactEmail = normalized.contactEmail();
        this.contactPhone = normalized.contactPhone();
    }

    public FactoryDetails details() {
        return new FactoryDetails(name, address, city, country, contactEmail, contactPhone);
    }
}
