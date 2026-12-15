package com.foodlogistics.subscription.billing;

import java.time.LocalDateTime;

public record SubscriptionRes(
        Long id,
        Long planId,
        String planName,
        SubscriptionStatus status,
        LocalDateTime currentPeriodStart,
        LocalDateTime currentPeriodEnd,
        LocalDateTime nextBillingAt,
        String paymentMethodLabel
) {
    public SubscriptionRes(Subscription subscription) {
        this(
                subscription.getId(),
                subscription.getPlan().getId(),
                subscription.getPlan().getName(),
                subscription.getStatus(),
                subscription.getCurrentPeriodStart(),
                subscription.getCurrentPeriodEnd(),
                subscription.getNextBillingAt(),
                subscription.getBillingKey().getMethodLabel()
        );
    }
}
