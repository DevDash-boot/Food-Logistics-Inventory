package com.foodlogistics.returnquality.disposal;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record ReturnDisposalReq(
        @NotNull @Positive Integer quantity,
        @NotBlank String reason
) {
}
