package com.foodlogistics.returnquality.disposal;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record InventoryDisposalRequestProcessReq(
        @NotNull @Positive Integer quantity
) {
}