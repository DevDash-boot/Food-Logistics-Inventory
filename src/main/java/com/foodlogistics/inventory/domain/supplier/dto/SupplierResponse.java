package com.foodlogistics.inventory.domain.supplier.dto;

import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.supplier.Supplier;

public class SupplierResponse {

    public record AddSupplier(
            Long id,
            String code,
            String name,
            InventoryStatus status
    ) {
        public static AddSupplier from(Supplier supplier) {
            return new AddSupplier(
                    supplier.getId(),
                    supplier.getCode(),
                    supplier.getName(),
                    supplier.getStatus()
            );
        }
    }

    public record ListSuppliers(
            Long id,
            String code,
            String name,
            InventoryStatus status
    ) {
        public static ListSuppliers from(Supplier supplier) {
            return new ListSuppliers(
                    supplier.getId(),
                    supplier.getCode(),
                    supplier.getName(),
                    supplier.getStatus()
            );
        }
    }
}
