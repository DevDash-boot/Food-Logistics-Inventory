package com.foodlogistics.inventory.domain.warehouse.dto;

import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class WarehouseRequest {

    public record AddWarehouse(
            @NotBlank(message = "창고 코드를 입력해주세요.") String code,
            @NotBlank(message = "창고 명을 입력해주세요.") String name
    ) {
        public Warehouse toEntity(Organization organization, String normalizedCode) {
            return Warehouse.builder()
                    .organization(organization)
                    .code(normalizedCode)
                    .name(name.strip())
                    .build();

        }
    }
    public record UpdateWarehouse(
            @Size(max = 255, message = "창고명은 255자 이하여야 합니다.")
            String name,
            InventoryStatus status
    ) {
    }
}
