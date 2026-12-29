package com.foodlogistics.inventory.domain.inventoryMovement.dto;

import java.time.LocalDateTime;
import com.foodlogistics.account.user.User;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryMovement.InventoryMovement;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public class InventoryMovementRequest {

    // 재고 이동 요청
    public record AddMovement(

            @NotNull(message = "이동 대상 LOT를 선택해 주세요.")
            @Positive(message = "LOT ID는 양수여야 합니다.")
            Long inventoryLotId,

            @NotNull(message = "출발 위치를 선택해 주세요.")
            @Positive(message = "출발 위치 ID는 양수여야 합니다.")
            Long fromLocationId,

            @NotNull(message = "도착 위치를 선택해 주세요.")
            @Positive(message = "도착 위치 ID는 양수여야 합니다.")
            Long toLocationId,

            @NotNull(message = "이동 수량을 입력해 주세요.")
            @Positive(message = "이동 수량은 1개 이상이어야 합니다.")
            Integer quantity,

            @NotBlank(message = "이동 사유를 입력해 주세요.")
            @Size(max = 255, message = "이동 사유는 255자 이하여야 합니다.")
            String reason

    ) {
        public InventoryMovement toEntity(
                InventoryLot inventoryLot,
                StorageLocation fromLocation,
                StorageLocation toLocation,
                User requestedBy,
                LocalDateTime requestedAt
        ) {
            return InventoryMovement.builder()
                    .inventoryLot(inventoryLot)
                    .fromLocation(fromLocation)
                    .toLocation(toLocation)
                    .quantity(quantity)
                    .reason(reason)
                    .requestedBy(requestedBy)
                    .requestedAt(requestedAt)
                    .build();
        }
    }
}