package com.foodlogistics.subscription.plan;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

@Component
@RequiredArgsConstructor
public class SubscriptionPlanDataInitializer implements ApplicationRunner {

    private final SubscriptionPlanRepository subscriptionPlanRepository;

    @Override
    public void run(ApplicationArguments args) {
        saveIfAbsent("STARTER_MONTHLY", "스타터", new BigDecimal("200000"));
        saveIfAbsent("BUSINESS_MONTHLY", "비즈니스", new BigDecimal("400000"));
    }

    private void saveIfAbsent(String code, String name, BigDecimal monthlyPrice) {
        if (!subscriptionPlanRepository.existsByCode(code)) {
            subscriptionPlanRepository.save(SubscriptionPlan.create(code, name, monthlyPrice, "KRW"));
        }
    }
}
