package com.foodlogistics.subscription.billing;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RefundReq(
        @NotBlank
        @Size(max = 255)
        String reason
) {
}