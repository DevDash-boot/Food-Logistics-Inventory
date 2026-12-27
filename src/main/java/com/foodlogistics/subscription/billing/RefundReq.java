package com.foodlogistics.subscription.billing;

import jakarta.validation.constraints.NotBlank;

public record RefundReq(
        @NotBlank String reason
) {
}