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
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.time.Clock;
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
    private final PaymentRefundService paymentRefundService;
    private final Clock clock;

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

            Subscription subscription = subscriptionRepository
                    .findFirstByOrganization_IdAndStatusInOrderByIdDesc(
                            organizationId,
                            List.of(SubscriptionStatus.PENDING)
                    )
                    .map(pending -> {
                        Payment latestPayment = paymentRepository
                                .findFirstBySubscription_IdOrderByIdDesc(pending.getId())
                                .orElseThrow(() -> new ApiException(
                                        ErrorCode.INVALID_STATE,
                                        "대기 구독의 결제 이력이 없습니다"
                                ));

                        if (latestPayment.getStatus() == PaymentStatus.READY) {
                            throw new ApiException(
                                    ErrorCode.DUPLICATE_REQUEST,
                                    "이미 결제가 진행 중입니다"
                            );
                        }

                        if (latestPayment.getStatus() != PaymentStatus.FAILED) {
                            throw new ApiException(
                                    ErrorCode.INVALID_STATE,
                                    "재시도할 수 없는 결제 상태입니다"
                            );
                        }

                        if (!pending.getPlan().getId().equals(plan.getId())) {
                            throw new ApiException(
                                    ErrorCode.INVALID_STATE,
                                    "대기 구독은 같은 플랜으로 재시도해야 합니다"
                            );
                        }

                        if (!pending.getBillingKey().getPortoneBillingKey()
                                .equals(request.billingKey())) {

                            BillingKey newBillingKey = getOrCreateBillingKey(
                                    organization,
                                    request.billingKey(),
                                    billingKeyDetails.methodLabel()
                            );

                            pending.changePendingBillingKey(newBillingKey);
                            subscriptionRepository.flush();
                        }

                        return pending;
                    })
                    .orElseGet(() -> {
                        BillingKey billingKey = getOrCreateBillingKey(
                                organization,
                                request.billingKey(),
                                billingKeyDetails.methodLabel()
                        );

                        return subscriptionRepository.save(
                                Subscription.create(organization, plan, billingKey)
                        );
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

    // 같은 조직의 활성 빌링키를 재사용하거나 새로 저장한다.
    private BillingKey getOrCreateBillingKey(
            Organization organization,
            String billingKeyValue,
            String methodLabel
    ) {
        return billingKeyRepository
                .findByPortoneBillingKey(billingKeyValue)
                .map(existing -> {
                    if (!existing.getOrganization().getId()
                            .equals(organization.getId())
                            || existing.getStatus() != BillingKeyStatus.ACTIVE) {
                        throw new ApiException(
                                ErrorCode.INVALID_STATE,
                                "사용할 수 없는 결제수단입니다"
                        );
                    }

                    return existing;
                })
                .orElseGet(() -> billingKeyRepository.save(
                        BillingKey.create(
                                organization,
                                billingKeyValue,
                                methodLabel
                        )
                ));
    }

    private ExistingReadyPayment findReadyPaymentForRecovery(
            Long organizationId,
            Long userId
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

            return new ExistingReadyPayment(
                    pending.getPlan().getId(),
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

    // 포트원에 결제가 없을 때 다시 청구할 빌링키. 새로 발급한 키가 오면 대기 구독의 결제수단도 교체
    private String billingKeyForRetry(
            Long organizationId,
            ExistingReadyPayment existing,
            SubscriptionReq request
    ) {
        if (!existing.planId().equals(request.planId())) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    "대기 구독은 같은 플랜으로 재시도해야 합니다"
            );
        }
        if (existing.billingKey().equals(request.billingKey())) {
            return existing.billingKey();
        }

        PortOnePaymentGateway.BillingKeyDetails details =
                portOnePaymentGateway.getBillingKeyDetails(request.billingKey());

        transactionTemplate.executeWithoutResult(status -> {
            Organization organization = findActiveOrganization(organizationId);
            Payment payment = paymentRepository.findByPaymentIdForUpdate(existing.paymentId())
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
            if (payment.getStatus() != PaymentStatus.READY) {
                throw new ApiException(
                        ErrorCode.DUPLICATE_REQUEST,
                        "결제 상태가 바뀌었습니다. 구독 상태를 확인해 주세요"
                );
            }
            payment.getSubscription().changePendingBillingKey(getOrCreateBillingKey(
                    organization,
                    request.billingKey(),
                    details.methodLabel()
            ));
        });
        return request.billingKey();
    }

    private PortOnePaymentGateway.PaymentDetails getOrRetryReadyPayment(
            Long organizationId,
            ExistingReadyPayment existing,
            SubscriptionReq request
    ) {
        try {
            return portOnePaymentGateway.getPayment(existing.paymentId());
        } catch (HttpClientErrorException.NotFound notFound) {
            // 포트원에 결제가 아직 없다면 새 ID를 만들지 않고 기존 ID로 요청을 재시도한다.
            String billingKey = billingKeyForRetry(organizationId, existing, request);
            try {
                portOnePaymentGateway.requestBillingPayment(
                        billingKey,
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
                userId
        );

        if (existing == null) {
            return null;
        }

        // 새 결제수단과 비교하기 전에 저장된 결제의 결과부터 확정한다.
        PortOnePaymentGateway.PaymentDetails payment =
                getOrRetryReadyPayment(organizationId, existing, request);

        if (!existing.paymentId().equals(payment.paymentId())) {
            throw new ApiException(ErrorCode.INVALID_STATE, "포트원 결제 ID가 일치하지 않습니다");
        }

        if ("PAID".equals(payment.status())) {
            verifyPaidPayment(existing.paymentId(), existing.amount(), payment);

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
        // 금액 불일치로 취소한 뒤 기록하지 못했거나 포트원 콘솔에서 직접 취소한 결제
        if ("CANCELLED".equals(payment.status())) {
            markPaymentFailed(existing.paymentId(), "포트원에서 취소된 결제");
            return null;
        }

        throw new ApiException(
                ErrorCode.DUPLICATE_REQUEST,
                "결제가 아직 처리 중입니다. 잠시 후 다시 시도해 주세요"
        );
    }

    public SubscriptionRes subscribe(
            Long organizationId,
            Long userId,
            SubscriptionReq request
    ) {
        try {
            return subscribeInternal(organizationId, userId, request);
        } catch (HttpClientErrorException error) {
            if (isInvalidBillingKey(error)) {
                throw new ApiException(
                        ErrorCode.INVALID_STATE,
                        "사용할 수 없는 결제수단입니다."
                );
            }

            throw new ApiException(ErrorCode.PAYMENT_SERVICE_UNAVAILABLE);
        } catch (RestClientException error) {
            // 연결 실패·시간 초과·포트원 서버 오류는 결제 실패로 확정하지 않는다.
            throw new ApiException(ErrorCode.PAYMENT_SERVICE_UNAVAILABLE);
        }
    }

    private SubscriptionRes subscribeInternal(Long organizationId, Long userId, SubscriptionReq request) {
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
        verifyPaidPayment(prepared.paymentId(), prepared.amount(), verifiedPayment);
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
            subscription.requestCancellation(LocalDateTime.now(clock));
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
            subscription.resumeCancellation(LocalDateTime.now(clock));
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

    // 연체 구독의 결제수단을 변경한다.
    // 포트원 조회는 DB 잠금을 잡기 전에 수행한다.
    public SubscriptionRes changeBillingKey(
            Long subscriptionId,
            Long organizationId,
            Long userId,
            String billingKeyValue
    ) {
        PortOnePaymentGateway.BillingKeyDetails details;

        try {
            details = portOnePaymentGateway.getBillingKeyDetails(billingKeyValue);
        } catch (HttpClientErrorException error) {
            if (isInvalidBillingKey(error)) {
                throw new ApiException(
                        ErrorCode.INVALID_STATE,
                        "사용할 수 없는 결제수단입니다"
                );
            }
            throw new ApiException(ErrorCode.PAYMENT_SERVICE_UNAVAILABLE);
        } catch (RestClientException error) {
            throw new ApiException(ErrorCode.PAYMENT_SERVICE_UNAVAILABLE);
        }

        return transactionTemplate.execute(status -> {
            Subscription subscription = subscriptionRepository
                    .findByIdForUpdate(subscriptionId)
                    .filter(item -> item.getOrganization().getId()
                            .equals(organizationId))
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

            if (subscription.getStatus() != SubscriptionStatus.PAST_DUE) {
                throw new ApiException(
                        ErrorCode.INVALID_STATE,
                        "갱신 실패 상태에서만 결제수단을 변경할 수 있습니다"
                );
            }

            // 이미 진행 중인 결제는 기존 빌링키로 처리될 수 있다.
            if (paymentRepository.existsBySubscription_IdAndStatus(
                    subscriptionId, PaymentStatus.READY
            )) {
                throw new ApiException(
                        ErrorCode.DUPLICATE_REQUEST,
                        "갱신 결제가 진행 중입니다"
                );
            }

            BillingKey billingKey = getOrCreateBillingKey(
                    subscription.getOrganization(),
                    billingKeyValue,
                    details.methodLabel()
            );

            subscription.changePastDueBillingKey(billingKey);

            eventPublisher.publishEvent(new AuditLogEvent(
                    organizationId,
                    userId,
                    "SUBSCRIPTION_BILLING_KEY_CHANGED",
                    "Subscription",
                    subscriptionId,
                    "연체 구독의 결제수단 변경"
            ));

            return new SubscriptionRes(subscription);
        });
    }

    private void verifyPaidPayment(
            String paymentId,
            BigDecimal expectedAmount,
            PortOnePaymentGateway.PaymentDetails payment
    ) {
        // 값이 빠진 응답은 결과를 확정할 수 없어 결제 대기 유지
        if (payment.amount() == null || payment.paidAt() == null) {
            throw new ApiException(ErrorCode.INVALID_STATE, "포트원 결제 금액 또는 시각 검증에 실패했습니다");
        }
        if (expectedAmount.compareTo(payment.amount()) != 0) {
            boolean cancelled = paymentRefundService.cancelMismatchedPayment(
                    paymentId, expectedAmount, payment.amount()
            );
            // 대기로 남기면 다른 결제수단으로도 재신청할 수 없어 실패로 확정
            markPaymentFailed(paymentId, "결제 금액 불일치, 플랜 " + expectedAmount.toPlainString()
                    + "원, 포트원 " + payment.amount().toPlainString()
                    + (cancelled ? "원, 포트원 취소 완료" : "원, 포트원 취소 확인 필요"));
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    cancelled
                            ? "결제 금액이 플랜 가격과 달라 결제를 취소했습니다. 다시 신청해 주세요"
                            : "결제 금액이 플랜 가격과 달라 구독을 시작하지 않았습니다. "
                            + "결제 취소를 확인하지 못했으니 운영자에게 문의해 주세요"
            );
        }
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

    private boolean isInvalidBillingKey(HttpClientErrorException error) {
        int status = error.getStatusCode().value();
        if (status != 400 && status != 404) {
            return false;
        }

        try {
            PortOneErrorResponse response =
                    error.getResponseBodyAs(PortOneErrorResponse.class);

            return response != null && (
                    "BillingKeyAlreadyDeletedError".equals(response.type())
                            || "BillingKeyNotFoundError".equals(response.type())
            );
        } catch (RuntimeException ignored) {
            // 오류 본문을 해석할 수 없으면 결제수단 오류로 단정하지 않는다.
            return false;
        }
    }

    private record PortOneErrorResponse(String type) {
    }

    private record ExistingReadyPayment(
            Long planId,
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
