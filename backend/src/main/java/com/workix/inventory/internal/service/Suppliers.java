package com.workix.inventory.internal.service;

import com.workix.inventory.InventoryErrorCode;
import com.workix.inventory.internal.domain.Supplier;
import com.workix.inventory.internal.domain.SupplierRepository;
import com.workix.shared.error.BusinessRuleException;

import java.util.UUID;

/** The check shared by everything that names a supplier. */
final class Suppliers {

    private Suppliers() {
    }

    /** @throws BusinessRuleException when it does not exist in the organization or was deactivated */
    static Supplier requireActive(SupplierRepository suppliers, UUID id) {
        Supplier supplier = suppliers.findById(id).orElseThrow(() -> new BusinessRuleException(
                InventoryErrorCode.UNKNOWN_SUPPLIER, "The supplier was not found."));
        if (!supplier.isActive()) {
            throw new BusinessRuleException(InventoryErrorCode.SUPPLIER_INACTIVE,
                    "Supplier '" + supplier.getName() + "' is deactivated. Choose another one or activate it first.");
        }
        return supplier;
    }
}
