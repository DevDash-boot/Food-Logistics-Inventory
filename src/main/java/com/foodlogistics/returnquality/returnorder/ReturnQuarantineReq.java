package com.foodlogistics.returnquality.returnorder;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record ReturnQuarantineReq(
        @NotNull @Positive Long inventoryLotId,
        @NotNull @Positive Long storageLocationId,
        @NotNull @Positive Integer quantity,
        @NotBlank String reason
) {
}
