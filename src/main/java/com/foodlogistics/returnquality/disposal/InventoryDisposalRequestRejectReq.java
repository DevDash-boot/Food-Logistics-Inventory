package com.foodlogistics.returnquality.disposal;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record InventoryDisposalRequestRejectReq(
        @NotBlank @Size(max = 1000) String reason
) {
}