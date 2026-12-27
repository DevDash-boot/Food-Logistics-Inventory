package com.foodlogistics.subscription.billing;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.subscription.plan.SubscriptionPlan;
import com.foodlogistics.subscription.plan.SubscriptionPlanRepository;
import com.foodlogistics.subscription.plan.SubscriptionPlanStatus;
import com.foodlogistics.subscription.portone.PortOnePaymentGateway;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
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
    private final ApplicationEventPublisher eventPublisher;
    private final PaymentCompletionService paymentCompletionService;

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

    private PreparedPayment preparePaymentAttempt(Long organizationId, Long userId, SubscriptionReq request,
                                                  PortOnePaymentGateway.BillingKeyDetails billingKeyDetails) {

        return transactionTemplate.execute(status -> {
            Organization organization = findActiveOrganization(organizationId);
            User user = userRepository.findById(userId)
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND_USER));
            if (user.getStatus() != UserStatus.ACTIVE || !user.getOrganization().getId().equals(organizationId)) {
                throw new ApiException(ErrorCode.FORBIDDEN);
            }
            SubscriptionPlan plan = findActivePlan(request.planId());
            ensureNoActiveSubscription(organizationId);

            Subscription subscription = subscriptionRepository.findFirstByOrganization_IdAndStatusInOrderByIdDesc(organizationId, List.of(SubscriptionStatus.PENDING))
                    .map(pending -> {
                        Payment latestPayment = paymentRepository
                                .findFirstBySubscription_IdOrderByIdDesc(pending.getId())
                                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_STATE, "대기 구독의 결제 이력이 없습니다"));
                        if (latestPayment.getStatus() == PaymentStatus.READY) {
                            throw new ApiException(ErrorCode.DUPLICATE_REQUEST, "이미 결제가 진행 중입니다");
                        }
                        if (latestPayment.getStatus() != PaymentStatus.FAILED) {
                            throw new ApiException(ErrorCode.INVALID_STATE, "재시도할 수 없는 결제 상태입니다");
                        }
                        if (!pending.getPlan().getId().equals(plan.getId())
                                || !pending.getBillingKey().getPortoneBillingKey()
                                .equals(request.billingKey())) {
                            throw new ApiException(ErrorCode.INVALID_STATE, "대기 구독은 같은 플랜과 결제수단으로 재시도해야 합니다");
                        }
                        return pending;
                    })
                    .orElseGet(() -> {
                        BillingKey billingKey = billingKeyRepository.save(
                                BillingKey.create(organization, request.billingKey(), billingKeyDetails.methodLabel())
                        );
                        return subscriptionRepository.save(Subscription.create(organization, plan, billingKey));
                    });
            String paymentId = createPaymentId();
            paymentRepository.save(Payment.create(subscription, user, paymentId, plan.getMonthlyPrice()));

            return new PreparedPayment(
                    subscription.getId(),
                    paymentId,
                    request.billingKey(),
                    "WMS 구독 - " + plan.getName(),
                    userId.toString(),
                    user.getName(),
                    plan.getMonthlyPrice(),
                    plan.getCurrency()
            );
        });
    }

    private ExistingReadyPayment findReadyPaymentForRecovery(
            Long organizationId,
            Long userId,
            SubscriptionReq request
    ) {
        return transactionTemplate.execute(status -> {
            findActiveOrganization(organizationId);

            User user = userRepository.findById(userId)
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND_USER));
            if (user.getStatus() != UserStatus.ACTIVE
                    || !user.getOrganization().getId().equals(organizationId)) {
                throw new ApiException(ErrorCode.FORBIDDEN);
            }

            Subscription pending = subscriptionRepository
                    .findFirstByOrganization_IdAndStatusInOrderByIdDesc(
                            organizationId,
                            List.of(SubscriptionStatus.PENDING)
                    )
                    .orElse(null);
            if (pending == null) {
                return null;
            }

            Payment latestPayment = paymentRepository
                    .findFirstBySubscription_IdOrderByIdDesc(pending.getId())
                    .orElseThrow(() -> new ApiException(
                            ErrorCode.INVALID_STATE,
                            "대기 구독의 결제 이력이 없습니다"
                    ));

            if (latestPayment.getStatus() != PaymentStatus.READY) {
                return null;
            }

            if (!pending.getPlan().getId().equals(request.planId())
                    || !pending.getBillingKey().getPortoneBillingKey()
                    .equals(request.billingKey())) {
                throw new ApiException(
                        ErrorCode.INVALID_STATE,
                        "대기 구독은 같은 플랜과 결제수단으로 재시도해야 합니다"
                );
            }

            return new ExistingReadyPayment(
                    latestPayment.getPaymentId(),
                    pending.getBillingKey().getPortoneBillingKey(),
                    "WMS 구독 - " + pending.getPlan().getName(),
                    userId.toString(),
                    user.getName(),
                    latestPayment.getAmount(),
                    pending.getPlan().getCurrency()
            );
        });
    }

    private PortOnePaymentGateway.PaymentDetails getOrRetryReadyPayment(ExistingReadyPayment existing) {
        try {
            return portOnePaymentGateway.getPayment(existing.paymentId());
        } catch (HttpClientErrorException.NotFound notFound) {
            // 포트원에 결제가 아직 없다면 새 ID를 만들지 않고 기존 ID로 요청을 재시도한다.
            try {
                portOnePaymentGateway.requestBillingPayment(
                        existing.billingKey(),
                        existing.paymentId(),
                        existing.orderName(),
                        existing.customerId(),
                        existing.customerName(),
                        existing.amount(),
                        existing.currency()
                );
            } catch (RuntimeException requestFailure) {
                // 요청 응답이 유실됐을 수 있으므로 먼저 같은 ID의 실제 상태를 다시 조회한다.
                try {
                    return portOnePaymentGateway.getPayment(existing.paymentId());
                } catch (RuntimeException lookupFailure) {
                    requestFailure.addSuppressed(lookupFailure);
                    throw requestFailure;
                }
            }
            return portOnePaymentGateway.getPayment(existing.paymentId());
        }
    }

    private SubscriptionRes recoverReadyPayment(
            Long organizationId,
            Long userId,
            SubscriptionReq request
    ) {
        ExistingReadyPayment existing = findReadyPaymentForRecovery(
                organizationId,
                userId,
                request
        );

        if (existing == null) {
            return null;
        }

        PortOnePaymentGateway.PaymentDetails payment = getOrRetryReadyPayment(existing);

        if (!existing.paymentId().equals(payment.paymentId())) {
            throw new ApiException(ErrorCode.INVALID_STATE, "포트원 결제 ID가 일치하지 않습니다");
        }

        if ("PAID".equals(payment.status())) {
            if (payment.amount() == null
                    || existing.amount().compareTo(payment.amount()) != 0
                    || payment.paidAt() == null) {
                throw new ApiException(ErrorCode.INVALID_STATE, "포트원 결제 금액 또는 시각 검증에 실패했습니다");
            }

            return transactionTemplate.execute(status -> {
                Subscription subscription = paymentCompletionService.completePaidPayment(
                        existing.paymentId(),
                        payment
                );
                return new SubscriptionRes(subscription);
            });
        }

        if ("FAILED".equals(payment.status())) {
            markPaymentFailed(existing.paymentId(), "포트원 결제 실패");
            return null;
        }

        throw new ApiException(
                ErrorCode.DUPLICATE_REQUEST,
                "결제가 아직 처리 중입니다. 잠시 후 다시 시도해 주세요"
        );
    }

    public SubscriptionRes subscribe(Long organizationId, Long userId, SubscriptionReq request) {
        SubscriptionRes recovered = recoverReadyPayment(organizationId, userId, request);
        if (recovered != null) {
            return recovered;
        }
        PortOnePaymentGateway.BillingKeyDetails billingKeyDetails =
                portOnePaymentGateway.getBillingKeyDetails(request.billingKey());
        PreparedPayment prepared = preparePaymentAttempt(
                organizationId,
                userId,
                request,
                billingKeyDetails
        );
        portOnePaymentGateway.requestBillingPayment(
                prepared.billingKey(),
                prepared.paymentId(),
                prepared.orderName(),
                prepared.customerId(),
                prepared.customerName(),
                prepared.amount(),
                prepared.currency()
        );

        PortOnePaymentGateway.PaymentDetails verifiedPayment =
                portOnePaymentGateway.getPayment(prepared.paymentId());
        if (!prepared.paymentId().equals(verifiedPayment.paymentId())) {
            throw new ApiException(ErrorCode.INVALID_STATE, "포트원 결제 ID가 일치하지 않습니다");
        }
        if ("FAILED".equals(verifiedPayment.status())) {
            markPaymentFailed(prepared.paymentId(), "포트원 결제 실패");
            throw new ApiException(ErrorCode.INVALID_STATE, "첫 결제에 실패했습니다");
        }
        if (!"PAID".equals(verifiedPayment.status())) {
            throw new ApiException(ErrorCode.INVALID_STATE, "포트원 결제가 완료되지 않았습니다");
        }
        if (verifiedPayment.amount() == null
                || prepared.amount().compareTo(verifiedPayment.amount()) != 0
                || verifiedPayment.paidAt() == null) {
            throw new ApiException(ErrorCode.INVALID_STATE, "포트원 결제 금액 또는 시각 검증에 실패했습니다");
        }
        return transactionTemplate.execute(status -> {
            Subscription subscription = paymentCompletionService.completePaidPayment(
                    prepared.paymentId(),
                    verifiedPayment
            );
            return new SubscriptionRes(subscription);
        });
    }

    @Transactional(readOnly = true)
    public SubscriptionRes findCurrent(Long organizationId) {
        Subscription subscription = subscriptionRepository
                .findFirstByOrganization_IdOrderByIdDesc(organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        return new SubscriptionRes(subscription);
    }

    @Transactional
    public SubscriptionRes cancel(Long subscriptionId, Long organizationId, Long userId) {
        Subscription subscription = subscriptionRepository.findByIdForUpdate(subscriptionId)
                .filter(item -> item.getOrganization().getId().equals(organizationId))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        SubscriptionStatus previousStatus = subscription.getStatus();
        try {
            subscription.requestCancellation(LocalDateTime.now());
        } catch (IllegalStateException e) {
            throw new ApiException(ErrorCode.INVALID_STATE, e.getMessage());
        }
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "SUBSCRIPTION_CANCEL_SCHEDULED",
                "Subscription",
                subscription.getId(),
                "구독 상태 " + previousStatus + " -> " + subscription.getStatus()
        ));

        return new SubscriptionRes(subscription);
    }

    @Transactional
    public SubscriptionRes resume(Long subscriptionId, Long organizationId, Long userId) {
        Subscription subscription = subscriptionRepository.findByIdForUpdate(subscriptionId)
                .filter(item -> item.getOrganization().getId().equals(organizationId))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        SubscriptionStatus previousStatus = subscription.getStatus();
        try {
            subscription.resumeCancellation(LocalDateTime.now());
        } catch (IllegalStateException e) {
            throw new ApiException(ErrorCode.INVALID_STATE, e.getMessage());
        }
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "SUBSCRIPTION_CANCEL_RESUMED",
                "Subscription",
                subscription.getId(),
                "구독 상태 " + previousStatus + " -> " + subscription.getStatus()
        ));

        return new SubscriptionRes(subscription);
    }

    private void markPaymentFailed(String paymentId, String reason) {
        transactionTemplate.execute(status -> {
            Payment payment = paymentRepository.findByPaymentIdForUpdate(paymentId)
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
            if (payment.getStatus() == PaymentStatus.READY) {
                payment.markFailed(reason);
                eventPublisher.publishEvent(new AuditLogEvent(
                        payment.getSubscription().getOrganization().getId(),
                        payment.getCreatedBy().getId(),
                        "PAYMENT_FAILED",
                        "Payment",
                        payment.getId(),
                        reason
                ));
            }
            return null;
        });
    }
    private record ExistingReadyPayment(
            String paymentId,
            String billingKey,
            String orderName,
            String customerId,
            String customerName,
            BigDecimal amount,
            String currency
    ) {
    }
    private record PreparedPayment(
            Long subscriptionId,
            String paymentId,
            String billingKey,
            String orderName,
            String customerId,
            String customerName,
            BigDecimal amount,
            String currency
    ) {
    }
}
