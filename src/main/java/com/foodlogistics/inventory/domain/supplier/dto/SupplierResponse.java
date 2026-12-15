package com.foodlogistics.inventory.domain.supplier.dto;

import com.foodlogistics.inventory.domain.supplier.Supplier;
import com.foodlogistics.inventory.domain.supplier.SupplierStatus;

public class SupplierResponse {

    public record AddSupplier(
            Long id,
            String code,
            String name,
            SupplierStatus status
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
            SupplierStatus status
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
