package com.foodlogistics.subscription.billing;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SubscriptionAccessService {

    private static final long PAST_DUE_GRACE_DAYS = 3;

    private final SubscriptionRepository subscriptionRepository;

    public void assertBusinessAccess(Long organizationId) {
        Subscription subscription = subscriptionRepository.findFirstByOrganization_IdOrderByIdDesc(organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.SUBSCRIPTION_REQUIRED));
        boolean allowed = subscription.getStatus() == SubscriptionStatus.ACTIVE
                || subscription.getStatus() == SubscriptionStatus.CANCEL_SCHEDULED;
        if (subscription.getStatus() == SubscriptionStatus.PAST_DUE
                && subscription.getCurrentPeriodEnd() != null) {
            LocalDateTime gracePeriodEnd = subscription.getCurrentPeriodEnd().plusDays(PAST_DUE_GRACE_DAYS);
            allowed = !LocalDateTime.now().isAfter(gracePeriodEnd);
        }
        if (!allowed) {
            throw new ApiException(ErrorCode.SUBSCRIPTION_REQUIRED);
        }
    }

    @Transactional
    public void recordBusinessMutation(Long organizationId) {
        Subscription subscription = subscriptionRepository.findFirstByOrganization_IdOrderByIdDesc(organizationId)
                .orElse(null);
        if (subscription == null) {
            return;
        }
        Subscription lockedSubscription = subscriptionRepository
                .findByIdForUpdate(subscription.getId())
                .orElse(null);
        if (lockedSubscription != null) {
            lockedSubscription.recordBusinessMutation(LocalDateTime.now());
        }
    }
}
