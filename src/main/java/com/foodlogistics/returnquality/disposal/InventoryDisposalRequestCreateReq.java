package com.foodlogistics.returnquality.disposal;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record InventoryDisposalRequestCreateReq(
        @NotNull Long inventoryBalanceId,
        @NotNull @Positive Integer quantity,
        @NotBlank @Size(max = 1000) String reason
) {
}