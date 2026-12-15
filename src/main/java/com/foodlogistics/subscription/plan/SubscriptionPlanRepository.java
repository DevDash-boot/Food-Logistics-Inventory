package com.foodlogistics.subscription.plan;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SubscriptionPlanRepository extends JpaRepository<SubscriptionPlan, Long> {
    List<SubscriptionPlan> findAllByStatusOrderByMonthlyPriceAsc(SubscriptionPlanStatus status);
    boolean existsByCode(String code);
}
