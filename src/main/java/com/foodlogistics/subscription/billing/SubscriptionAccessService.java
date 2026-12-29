package com.foodlogistics.subscription.billing;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SubscriptionAccessService {

    private static final long PAST_DUE_GRACE_DAYS = 3;

    private final SubscriptionRepository subscriptionRepository;
    private final PaymentRepository paymentRepository;
    private final Clock clock;

    // 업무 변경 요청에 유효한 구독이 있는지 확인한다.
    public void assertBusinessAccess(Long organizationId) {
        Subscription subscription = subscriptionRepository
                .findFirstByOrganization_IdOrderByIdDesc(organizationId)
                .orElseThrow(() ->
                        new ApiException(ErrorCode.SUBSCRIPTION_REQUIRED)
                );

        validateBusinessAccess(subscription);
    }

    // 구독 상태, 이용 기간, 환불 대기 여부를 확인한다.
    private void validateBusinessAccess(Subscription subscription) {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime periodEnd = subscription.getCurrentPeriodEnd();
        SubscriptionStatus status = subscription.getStatus();

        boolean allowed = periodEnd != null && (
                ((status == SubscriptionStatus.ACTIVE
                        || status == SubscriptionStatus.PAST_DUE)
                        && !now.isAfter(
                        periodEnd.plusDays(PAST_DUE_GRACE_DAYS)
                ))
                        || (status == SubscriptionStatus.CANCEL_SCHEDULED
                        && now.isBefore(periodEnd))
        );

        if (!allowed) {
            throw new ApiException(ErrorCode.SUBSCRIPTION_REQUIRED);
        }

        // 환불 처리 중에는 새로운 업무 변경을 차단한다.
        if (paymentRepository.existsBySubscription_IdAndStatus(
                subscription.getId(),
                PaymentStatus.REFUND_PENDING
        )) {
            throw new ApiException(ErrorCode.SUBSCRIPTION_REQUIRED);
        }
    }

    // 업무 변경 트랜잭션 안에서 구독을 잠그고 사용 기록을 남긴다.
    // 업무 변경이 롤백되면 사용 기록도 함께 롤백된다.
    @Transactional(propagation = Propagation.MANDATORY)
    public void beginBusinessMutation(Long organizationId) {
        Subscription subscription = subscriptionRepository
                .findTopByOrganization_IdOrderByIdDesc(organizationId)
                .orElseThrow(() ->
                        new ApiException(ErrorCode.SUBSCRIPTION_REQUIRED)
                );

        validateBusinessAccess(subscription);

        subscription.recordBusinessMutation(LocalDateTime.now(clock));
    }

    // 기존 인터셉터에서 호출하는 업무 변경 기록 메서드다.
    @Transactional
    public void recordBusinessMutation(Long organizationId) {
        Subscription subscription = subscriptionRepository
                .findFirstByOrganization_IdOrderByIdDesc(organizationId)
                .orElse(null);

        if (subscription == null) {
            return;
        }

        Subscription lockedSubscription = subscriptionRepository
                .findByIdForUpdate(subscription.getId())
                .orElse(null);

        if (lockedSubscription != null) {
            lockedSubscription.recordBusinessMutation(
                    LocalDateTime.now(clock)
            );
        }
    }
}