package com.workix.inventory.internal.domain;

import java.util.Objects;

/** What describes a supplier. Text is trimmed, blank becomes empty. */
public record SupplierDetails(String name, String contactName, String email, String phone, String address,
        String notes) {

    public SupplierDetails {
        name = Objects.requireNonNull(Text.blankToNull(name), "name");
        contactName = Text.blankToNull(contactName);
        email = Text.blankToNull(email);
        phone = Text.blankToNull(phone);
        address = Text.blankToNull(address);
        notes = Text.blankToNull(notes);
    }
}
