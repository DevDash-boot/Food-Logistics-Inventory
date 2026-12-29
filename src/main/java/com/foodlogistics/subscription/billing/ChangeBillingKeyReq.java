package com.foodlogistics.subscription.billing;

import jakarta.validation.constraints.NotBlank;

public record ChangeBillingKeyReq(
        @NotBlank String billingKey
) {
}