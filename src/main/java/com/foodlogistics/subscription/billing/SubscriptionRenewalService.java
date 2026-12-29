package com.foodlogistics.subscription.billing;

import com.foodlogistics.account.user.User;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.subscription.portone.PortOnePaymentGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.HttpClientErrorException;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

@Slf4j
@Service
@RequiredArgsConstructor
public class SubscriptionRenewalService {

    private static final int BATCH_SIZE = 100;
    private static final int MAX_RETRIES = 3;

    private final SubscriptionRepository subscriptionRepository;
    private final PaymentRepository paymentRepository;
    private final TransactionTemplate transactionTemplate;
    private final ApplicationEventPublisher eventPublisher;
    private final PortOnePaymentGateway portOnePaymentGateway;
    private final PaymentCompletionService paymentCompletionService;
    private final PaymentRefundService paymentRefundService;
    private final Clock clock;

    public void expireScheduledCancellations() {
        LocalDateTime now = LocalDateTime.now(clock);
        Pageable pageable = PageRequest.of(0, BATCH_SIZE);

        List<Long> subscriptionIds = subscriptionRepository
                .findAllByStatusAndCurrentPeriodEndLessThanEqualOrderByCurrentPeriodEndAscIdAsc(
                        SubscriptionStatus.CANCEL_SCHEDULED, now, pageable)
                .map(Subscription::getId)
                .toList();

        for (Long subscriptionId : subscriptionIds) {
            try {
                transactionTemplate.executeWithoutResult(status ->
                        expireCancellation(subscriptionId, now));
            } catch (RuntimeException e) {
                log.error("구독 기간 종료 처리 실패. subscriptionId={}", subscriptionId, e);
            }
        }
    }

    public void processDueRenewals() {
        LocalDateTime now = LocalDateTime.now(clock);
        Pageable pageable = PageRequest.of(0, BATCH_SIZE);

        List<Long> subscriptionIds = subscriptionRepository
                .findAllByStatusInAndNextBillingAtLessThanEqualOrderByNextBillingAtAscIdAsc(
                        List.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.PAST_DUE),
                        now,
                        pageable)
                .map(Subscription::getId)
                .toList();

        for (Long subscriptionId : subscriptionIds) {
            try {
                processRenewal(subscriptionId, now);
            } catch (RuntimeException e) {
                // 결제 상태가 불확실하면 READY로 보존하고 다음 실행 때 같은 ID로 다시 조회한다.
                log.error("구독 갱신 처리 실패. subscriptionId={}", subscriptionId, e);
            }
        }
    }

    private void processRenewal(Long subscriptionId, LocalDateTime now) {
        RenewalAttempt attempt = prepareRenewalAttempt(subscriptionId, now);
        if (attempt == null) {
            return;
        }

        PortOnePaymentGateway.PaymentDetails verifiedPayment = getOrRequestPayment(attempt);

        // 삭제되거나 존재하지 않는 빌링키로 갱신 요청이 거절된 경우다.
        if (verifiedPayment == null) {
            failRenewal(attempt, "포트원 갱신 결제 실패");
            return;
        }

        if (!attempt.paymentId().equals(verifiedPayment.paymentId())) {
            throw new PaymentVerificationMismatchException("포트원 결제 ID가 일치하지 않습니다");
        }

        if ("PAID".equals(verifiedPayment.status())) {
            if (verifiedPayment.amount() == null || verifiedPayment.paidAt() == null) {
                throw new PaymentVerificationMismatchException("갱신 결제 금액 또는 시각 검증에 실패했습니다");
            }
            if (attempt.amount().compareTo(verifiedPayment.amount()) != 0) {
                // 취소 전에 실패로 바꾸면 자동 재시도로 다시 청구되므로 취소 확인까지 READY 유지
                if (paymentRefundService.cancelMismatchedPayment(
                        attempt.paymentId(), attempt.amount(), verifiedPayment.amount())) {
                    failRenewal(attempt, "갱신 결제 금액 불일치, 플랜 " + attempt.amount().toPlainString()
                            + "원, 포트원 " + verifiedPayment.amount().toPlainString() + "원, 포트원 취소 완료");
                }
                return;
            }
            transactionTemplate.executeWithoutResult(status ->
                    paymentCompletionService.completePaidPayment(attempt.paymentId(), verifiedPayment));
            return;
        }

        if ("FAILED".equals(verifiedPayment.status())) {
            failRenewal(attempt, "포트원 갱신 결제 실패");
        }
        // 금액 불일치 취소의 응답을 받지 못했거나 포트원 콘솔에서 직접 취소한 결제
        if ("CANCELLED".equals(verifiedPayment.status())) {
            failRenewal(attempt, "포트원에서 취소된 갱신 결제");
        }
        // 아직 처리 중인 상태는 그대로 둔다. 다음 스케줄 실행에서 같은 결제 ID를 조회한다.
    }

    private void failRenewal(RenewalAttempt attempt, String reason) {
        transactionTemplate.executeWithoutResult(status ->
                applyRenewalFailure(attempt.paymentId(), LocalDateTime.now(clock), reason));
    }

    private RenewalAttempt prepareRenewalAttempt(Long subscriptionId, LocalDateTime now) {
        return transactionTemplate.execute(status -> {
            Subscription subscription = subscriptionRepository.findByIdForUpdate(subscriptionId)
                    .orElse(null);

            if (subscription == null
                    || (subscription.getStatus() != SubscriptionStatus.ACTIVE
                    && subscription.getStatus() != SubscriptionStatus.PAST_DUE)
                    || subscription.getNextBillingAt() == null
                    || subscription.getNextBillingAt().isAfter(now)) {
                return null;
            }

            if (subscription.getCurrentPeriodEnd() == null) {
                throw new IllegalStateException("구독 이용 기간 종료 시각이 없습니다");
            }

            Payment previousPayment = paymentRepository
                    .findFirstBySubscription_IdOrderByIdDesc(subscriptionId)
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

            User billingOwner = previousPayment.getCreatedBy();
            int attemptNumber = subscription.getStatus() == SubscriptionStatus.ACTIVE
                    ? 0
                    : subscription.getRetryCount() + 1;

            String billingPeriod = YearMonth.from(subscription.getCurrentPeriodEnd())
                    .format(DateTimeFormatter.ofPattern("yyyyMM"));
            String legacyPaymentId = "sub-" + subscriptionId
                    + "-" + billingPeriod
                    + "-attempt-" + attemptNumber;

// 기존에 생성된 갱신 결제는 같은 ID를 유지한다.
            Payment payment = paymentRepository
                    .findByPaymentIdForUpdate(legacyPaymentId)
                    .orElse(null);

            String paymentId;

            if (payment != null) {
                paymentId = payment.getPaymentId();
            } else {
                Payment initialPayment = paymentRepository
                        .findFirstBySubscription_IdOrderByIdAsc(subscriptionId)
                        .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

                paymentId = renewalPaymentId(
                        initialPayment.getPaymentId(),
                        billingPeriod,
                        attemptNumber
                );

                payment = paymentRepository
                        .findByPaymentIdForUpdate(paymentId)
                        .orElse(null);
            }

            if (payment != null && payment.getStatus() == PaymentStatus.FAILED) {
                applyRenewalFailure(subscription, payment, now, payment.getFailureReason());
                return null;
            }

            if (payment == null) {
                payment = paymentRepository.save(Payment.create(
                        subscription,
                        billingOwner,
                        paymentId,
                        subscription.getPlan().getMonthlyPrice()
                ));
            }

            return new RenewalAttempt(
                    paymentId,
                    subscription.getBillingKey().getPortoneBillingKey(),
                    "WMS 구독 갱신 - " + subscription.getPlan().getName(),
                    billingOwner.getId().toString(),
                    billingOwner.getName(),
                    payment.getAmount(),
                    subscription.getPlan().getCurrency()
            );
        });
    }

    private PortOnePaymentGateway.PaymentDetails getOrRequestPayment(
            RenewalAttempt attempt
    ) {
        try {
            return portOnePaymentGateway.getPayment(attempt.paymentId());
        } catch (HttpClientErrorException.NotFound notFound) {
            try {
                portOnePaymentGateway.requestBillingPayment(
                        attempt.billingKey(),
                        attempt.paymentId(),
                        attempt.orderName(),
                        attempt.customerId(),
                        attempt.customerName(),
                        attempt.amount(),
                        attempt.currency()
                );
            } catch (HttpClientErrorException.Conflict conflict) {
                // 같은 결제 ID가 이미 접수됐을 수 있어 상태를 다시 조회한다.
            } catch (HttpClientErrorException error) {
                if (!isInvalidBillingKey(error)) {
                    throw error;
                }

                // 다른 요청에서 결제가 접수됐는지 먼저 확인한다.
                try {
                    return portOnePaymentGateway.getPayment(attempt.paymentId());
                } catch (HttpClientErrorException.NotFound paymentNotFound) {
                    return null;
                }
            }

            return portOnePaymentGateway.getPayment(attempt.paymentId());
        }
    }

    // 빌링키 자체가 유효하지 않은 오류만 갱신 실패로 분류한다.
    private boolean isInvalidBillingKey(HttpClientErrorException error) {
        int status = error.getStatusCode().value();
        if (status != 400 && status != 404) {
            return false;
        }

        PortOneErrorResponse response =
                error.getResponseBodyAs(PortOneErrorResponse.class);

        return response != null && (
                "BillingKeyAlreadyDeletedError".equals(response.type())
                        || "BillingKeyNotFoundError".equals(response.type())
        );
    }

    private record PortOneErrorResponse(String type) {
    }

    private void applyRenewalFailure(String paymentId, LocalDateTime now, String reason) {
        Payment payment = paymentRepository.findByPaymentIdForUpdate(paymentId)
                .orElse(null);
        if (payment == null) {
            return;
        }

        Subscription subscription = subscriptionRepository
                .findByIdForUpdate(payment.getSubscription().getId())
                .orElse(null);
        if (subscription == null) {
            return;
        }

        applyRenewalFailure(subscription, payment, now, reason);
    }

    private void applyRenewalFailure(
            Subscription subscription,
            Payment payment,
            LocalDateTime now,
            String reason
    ) {
        if (payment.getStatus() == PaymentStatus.READY) {
            payment.markFailed(reason);
            eventPublisher.publishEvent(new AuditLogEvent(
                    subscription.getOrganization().getId(),
                    payment.getCreatedBy().getId(),
                    "PAYMENT_FAILED",
                    "Payment",
                    payment.getId(),
                    reason
            ));
        } else if (payment.getStatus() != PaymentStatus.FAILED) {
            return;
        }

        SubscriptionStatus previousStatus = subscription.getStatus();
        LocalDateTime nextRetryAt = now.plusDays(1);

        if (previousStatus == SubscriptionStatus.ACTIVE) {
            subscription.markPastDue(nextRetryAt);
        } else if (previousStatus == SubscriptionStatus.PAST_DUE) {
            subscription.recordRenewalRetryFailure(nextRetryAt, MAX_RETRIES);
        } else {
            return;
        }

        eventPublisher.publishEvent(new AuditLogEvent(
                subscription.getOrganization().getId(),
                payment.getCreatedBy().getId(),
                "SUBSCRIPTION_RENEWAL_FAILED",
                "Subscription",
                subscription.getId(),
                "자동 갱신 실패 후 구독 상태: "
                        + previousStatus + " → " + subscription.getStatus()
                        + ", 재시도 횟수: " + subscription.getRetryCount()
        ));
    }

    private void expireCancellation(Long subscriptionId, LocalDateTime now) {
        Subscription subscription = subscriptionRepository.findByIdForUpdate(subscriptionId)
                .orElse(null);

        if (subscription == null
                || subscription.getStatus() != SubscriptionStatus.CANCEL_SCHEDULED
                || subscription.getCurrentPeriodEnd() == null
                || subscription.getCurrentPeriodEnd().isAfter(now)) {
            return;
        }

        Payment latestPayment = paymentRepository
                .findFirstBySubscription_IdOrderByIdDesc(subscriptionId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        SubscriptionStatus previousStatus = subscription.getStatus();
        subscription.cancelAtPeriodEnd(now);

        eventPublisher.publishEvent(new AuditLogEvent(
                subscription.getOrganization().getId(),
                latestPayment.getCreatedBy().getId(),
                "SUBSCRIPTION_CANCELLED",
                "Subscription",
                subscription.getId(),
                "스케줄러의 기간 종료 처리로 구독 상태 변경: "
                        + previousStatus + " → " + subscription.getStatus()
        ));
    }

    // 최초 결제의 고유 ID와 갱신 기간·회차를 기반으로 일관된 ID를 만든다.
    static String renewalPaymentId(
            String initialPaymentId,
            String billingPeriod,
            int attemptNumber
    ) {
        String source = initialPaymentId
                + ":" + billingPeriod
                + ":" + attemptNumber;

        UUID id = UUID.nameUUIDFromBytes(
                source.getBytes(StandardCharsets.UTF_8)
        );

        return "wms-renew-" + id;
    }

    private record RenewalAttempt(
            String paymentId,
            String billingKey,
            String orderName,
            String customerId,
            String customerName,
            java.math.BigDecimal amount,
            String currency
    ) {
    }
}