package com.foodlogistics.inventory.domain.StorageLocation.dto;

import com.foodlogistics.inventory.domain.StorageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.StorageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public class StorageLocationRequest {

    public record AddStorageLocation (
            @NotBlank(message = "보관 위치 코드를 입력해 주세요.") String code,
            @NotNull(message = "보관 유형을 선택해 주세요.") StorageType storageType,
            @NotNull(message = "최대 보관 용량을 입력해 주세요.")
            @Positive(message = "최대 보관 용량은 0보다 커야 합니다.") Integer capacity
    ){
        public StorageLocation toEntity(
                String normalizedCode,
                Warehouse warehouse
        ) {
            return StorageLocation.builder()
                    .warehouse(warehouse)
                    .code(normalizedCode)
                    .storageType(storageType)
                    .capacity(capacity)
                    .usedCapacity(0)
                    .active(true)
                    .build();
        }
    }

    public record UpdateStorageLocation(
            String code,
            Boolean active
    ) {}
}
