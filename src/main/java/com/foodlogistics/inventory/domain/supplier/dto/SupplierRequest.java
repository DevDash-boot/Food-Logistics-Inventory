package com.foodlogistics.inventory.domain.supplier.dto;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.inventory.domain.supplier.Supplier;
import com.foodlogistics.inventory.domain.supplier.SupplierStatus;
import jakarta.validation.constraints.NotBlank;

public class SupplierRequest {

    public record AddSupplier(
            @NotBlank(message = "거래처 코드를 입력해주세요.") String code,
            @NotBlank(message = "거래처명을 입력해주세요.") String name
    ) {
        public Supplier toEntity(Organization organization, String normalizedCode) {
            return Supplier.builder()
                    .organization(organization)
                    .code(normalizedCode)
                    .name(name.strip())
                    .status(SupplierStatus.ACTIVE)
                    .build();
        }
    }

    public record UpdateSupplier(String name, SupplierStatus status) {}
}
