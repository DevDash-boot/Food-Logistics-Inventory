package com.foodlogistics.subscription.plan;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SubscriptionPlanService {

    private final SubscriptionPlanRepository subscriptionPlanRepository;

    public List<SubscriptionPlanRes> findActivePlans() {
        return subscriptionPlanRepository
                .findAllByStatusOrderByMonthlyPriceAsc(SubscriptionPlanStatus.ACTIVE)
                .stream()
                .map(SubscriptionPlanRes::new)
                .toList();
    }
}
