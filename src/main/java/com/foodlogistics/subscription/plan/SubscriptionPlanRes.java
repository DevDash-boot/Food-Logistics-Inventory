package com.foodlogistics.subscription.plan;

import java.math.BigDecimal;

public record SubscriptionPlanRes(Long id, String code, String name, BigDecimal monthlyPrice, String currency) {
    public SubscriptionPlanRes(SubscriptionPlan plan) {
        this(
                plan.getId(),
                plan.getCode(),
                plan.getName(),
                plan.getMonthlyPrice(),
                plan.getCurrency());
    }
}
