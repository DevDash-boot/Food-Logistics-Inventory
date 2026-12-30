package com.foodlogistics.returnquality.returnorder;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.util.List;

public record ReturnOrderReq(@NotNull @Positive Long outboundOrderId,
                             @NotBlank String reason,
                             @NotEmpty List<@NotNull @Valid ReturnLineReq> lines) {

    public record ReturnLineReq(@NotNull @Positive Long productId,
                                @NotNull @Positive Integer quantity
    ) {
    }
}


