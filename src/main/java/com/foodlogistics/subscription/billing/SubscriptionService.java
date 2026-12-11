package com.foodlogistics.subscription.billing;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.subscription.plan.SubscriptionPlan;
import com.foodlogistics.subscription.plan.SubscriptionPlanRepository;
import com.foodlogistics.subscription.plan.SubscriptionPlanStatus;
import com.foodlogistics.subscription.portone.PortOnePaymentGateway;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SubscriptionService {

    private final UserRepository userRepository;
    private final SubscriptionPlanRepository subscriptionPlanRepository;
    private final BillingKeyRepository billingKeyRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final PaymentRepository paymentRepository;
    private final PortOnePaymentGateway portOnePaymentGateway;
    private final TransactionTemplate transactionTemplate;
    private final EntityManager entityManager;

    private String createPaymentId() {
        return "wms-sub-" + UUID.randomUUID();
    }

    private Organization findActiveOrganization(Long organizationId) {
        Organization organization = entityManager.find(
                Organization.class,
                organizationId,
                LockModeType.PESSIMISTIC_WRITE
        );
        if (organization == null) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }
        if (organization.getStatus() != OrganizationStatus.ACTIVE) {
            throw new ApiException(ErrorCode.FORBIDDEN, "비활성 조직은 구독을 신청할 수 없습니다");
        }
        return organization;
    }

    private SubscriptionPlan findActivePlan(Long planId) {
        return subscriptionPlanRepository.findById(planId)
                .filter(plan -> plan.getStatus() == SubscriptionPlanStatus.ACTIVE)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
    }

    private void ensureNoActiveSubscription(Long organizationId) {
        boolean hasActiveSubscription = subscriptionRepository.existsByOrganization_IdAndStatusIn(
                organizationId,
                List.of(
                        SubscriptionStatus.ACTIVE,
                        SubscriptionStatus.PAST_DUE,
                        SubscriptionStatus.CANCEL_SCHEDULED
                )
        );
        if (hasActiveSubscription) {
            throw new ApiException(ErrorCode.DUPLICATE_REQUEST, "이미 유효한 구독이 있습니다");
        }
    }
}
