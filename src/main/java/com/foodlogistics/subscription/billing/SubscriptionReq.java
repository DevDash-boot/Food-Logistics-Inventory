package com.foodlogistics.subscription.billing;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record SubscriptionReq(
        @NotNull @Positive Long planId,
        @NotBlank String billingKey
) {
}
