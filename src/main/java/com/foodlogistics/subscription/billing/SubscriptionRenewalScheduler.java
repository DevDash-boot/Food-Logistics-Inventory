package com.foodlogistics.subscription.billing;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class SubscriptionRenewalScheduler {

    private final SubscriptionRenewalService subscriptionRenewalService;

    @Scheduled(fixedDelayString = "${subscription.billing.scheduler-delay-ms:60000}")
    public void processSubscriptionJobs() {
        subscriptionRenewalService.processDueRenewals();

        subscriptionRenewalService.expireScheduledCancellations();
    }
}
