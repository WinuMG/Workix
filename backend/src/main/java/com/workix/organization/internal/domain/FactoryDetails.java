package com.workix.organization.internal.domain;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The organization's factory details (FR-01). Everything but the name is optional. */
public record FactoryDetails(
        @NotBlank @Size(max = 200) String name,
        @Size(max = 500) String address,
        @Size(max = 100) String city,
        @Size(max = 100) String country,
        @Email @Size(max = 254) String contactEmail,
        @Size(max = 50) String contactPhone) {

    /** Trims every value and turns blank optional values into {@code null}. */
    public FactoryDetails normalized() {
        return new FactoryDetails(name.trim(), blankToNull(address), blankToNull(city), blankToNull(country),
                blankToNull(contactEmail), blankToNull(contactPhone));
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
