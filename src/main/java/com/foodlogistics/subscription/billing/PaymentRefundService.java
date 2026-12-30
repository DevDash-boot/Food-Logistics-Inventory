package com.foodlogistics.subscription.billing;

import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.subscription.portone.PortOnePaymentGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

@Service
@RequiredArgsConstructor
@Slf4j
public class PaymentRefundService {

    private final PaymentRepository paymentRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final PortOnePaymentGateway portOnePaymentGateway;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public PaymentRes refund(
            Long paymentId,
            Long organizationId,
            Long userId,
            String reason
    ) {
        RefundAttempt attempt = prepareRefund(
                paymentId, organizationId, userId, reason
        );

        // DB 트랜잭션이 끝난 뒤 포트원에 조회한다.
        try {
            PortOnePaymentGateway.PaymentDetails currentPayment =
                    portOnePaymentGateway.getPayment(attempt.paymentId());

            verifyRefundAttempt(attempt, currentPayment);

            if ("CANCELLED".equals(currentPayment.status())) {
                return finishRefund(
                        attempt, currentPayment, organizationId, userId
                );
            }

            if (!"PAID".equals(currentPayment.status())) {
                throw new ApiException(
                        ErrorCode.INVALID_STATE,
                        "포트원 결제가 환불 가능한 상태가 아닙니다"
                );
            }

            // 포트원이 아직 PAID면 취소 결과가 확정되지 않은 상태다.
            // 같은 멱등 키로 다시 요청하므로 중복 취소되지 않는다.
            PortOnePaymentGateway.CancellationDetails cancellation =
                    portOnePaymentGateway.cancelPayment(
                            attempt.paymentId(), attempt.reason(), attempt.requestKey()
                    );

            if ("FAILED".equals(cancellation.status())) {
                revertRefundRequest(attempt, organizationId, userId);
                throw new ApiException(
                        ErrorCode.CONFLICT,
                        "포트원 결제 취소에 실패했습니다. 다시 시도해 주세요."
                );
            }

            if ("SUCCEEDED".equals(cancellation.status())) {
                PortOnePaymentGateway.PaymentDetails cancelledPayment =
                        portOnePaymentGateway.getPayment(attempt.paymentId());

                verifyRefundAttempt(attempt, cancelledPayment);

                if ("CANCELLED".equals(cancelledPayment.status())) {
                    return finishRefund(
                            attempt, cancelledPayment, organizationId, userId
                    );
                }
            } else if (!"REQUESTED".equals(cancellation.status())) {
                throw new ApiException(ErrorCode.PAYMENT_SERVICE_UNAVAILABLE);
            }

            // 취소 완료가 확인되기 전에는 환불 대기 상태를 유지한다.
            return transactionTemplate.execute(status ->
                    new PaymentRes(
                            paymentRepository.findById(attempt.id())
                                    .orElseThrow(() -> new ApiException(
                                            ErrorCode.NOT_FOUND
                                    ))
                    )
            );

        } catch (RestClientException e) {
            // 취소 결과가 불확실하면 REFUND_PENDING을 유지한다.
            throw new ApiException(ErrorCode.PAYMENT_SERVICE_UNAVAILABLE);
        }
    }

    // 금액이 다른 결제를 포트원에서 취소. 취소 완료가 확인되면 true
    boolean cancelMismatchedPayment(
            String paymentId,
            BigDecimal expectedAmount,
            BigDecimal actualAmount
    ) {
        String result;
        try {
            // 고정된 멱등 키로 재시도 때 중복 취소 방지
            result = portOnePaymentGateway.cancelPayment(
                    paymentId, "결제 금액 불일치", paymentId + ":amount-mismatch"
            ).status();
        } catch (RestClientException e) {
            result = e.getClass().getSimpleName();
        }

        boolean cancelled = "SUCCEEDED".equals(result);
        log.error("구독 결제 금액 불일치. paymentId={}, expected={}, actual={}, cancelled={}, result={}",
                paymentId, expectedAmount, actualAmount, cancelled, result);
        return cancelled;
    }

    // 결제와 구독을 잠그고 환불 가능 여부를 확인한 뒤 요청을 저장한다.
    private RefundAttempt prepareRefund(
            Long paymentId,
            Long organizationId,
            Long userId,
            String reason
    ) {
        return transactionTemplate.execute(status -> {
            Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

            Subscription subscription = subscriptionRepository
                    .findByIdForUpdate(payment.getSubscription().getId())
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

            if (!subscription.getOrganization().getId().equals(organizationId)) {
                throw new ApiException(ErrorCode.NOT_FOUND);
            }

            // 기존 환불 요청은 저장된 요청 정보로 확인한다.
            if (payment.getStatus() == PaymentStatus.REFUND_PENDING) {
                return new RefundAttempt(
                        payment.getId(),
                        payment.getPaymentId(),
                        payment.getAmount(),
                        payment.getRefundReason(),
                        payment.getRefundRequestedBy(),
                        payment.getRefundRequestedAt()
                );
            }

            if (payment.getStatus() != PaymentStatus.PAID
                    || payment.getRefundedAmount().signum() > 0) {
                throw new ApiException(
                        ErrorCode.CONFLICT,
                        "환불할 수 있는 결제 상태가 아닙니다"
                );
            }

            // DB 저장 정밀도에 맞춘 요청 시각. 재시도 때 같은 멱등 키 유지
            LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);

            if (payment.getPaidAt() == null
                    || now.isAfter(payment.getPaidAt().plusDays(7))) {
                throw new ApiException(
                        ErrorCode.CONFLICT,
                        "결제 후 7일이 지나 환불할 수 없습니다"
                );
            }

            LocalDateTime lastUse = subscription.getLastBusinessMutationAt();

            if (lastUse != null && !lastUse.isBefore(payment.getPaidAt())) {
                throw new ApiException(
                        ErrorCode.CONFLICT,
                        "결제 후 업무 기능을 사용해 환불할 수 없습니다"
                );
            }

            if (subscription.getStatus() != SubscriptionStatus.ACTIVE
                    && subscription.getStatus() != SubscriptionStatus.CANCEL_SCHEDULED) {
                throw new ApiException(
                        ErrorCode.INVALID_STATE,
                        "현재 구독 상태에서는 환불할 수 없습니다"
                );
            }

            payment.requestRefund(reason, userId, now);

            return new RefundAttempt(
                    payment.getId(),
                    payment.getPaymentId(),
                    payment.getAmount(),
                    reason,
                    userId,
                    now
            );
        });
    }

    // DB에서 읽은 결제 정보와 포트원 조회 결과를 비교한다.
    private void verifyRefundAttempt(
            RefundAttempt attempt,
            PortOnePaymentGateway.PaymentDetails verified
    ) {
        if (verified == null
                || !attempt.paymentId().equals(verified.paymentId())
                || verified.amount() == null
                || attempt.amount().compareTo(verified.amount()) != 0) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    "포트원 결제 정보 검증에 실패했습니다"
            );
        }
    }

    // 취소 실패가 확정된 요청만 결제 완료 상태로 되돌린다.
    private void revertRefundRequest(RefundAttempt attempt, Long organizationId, Long userId) {
        transactionTemplate.executeWithoutResult(status -> {
            Payment payment = paymentRepository.findByIdForUpdate(attempt.id())
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

            // 그사이 완료됐거나 새로 요청된 환불은 유지
            if (payment.getStatus() != PaymentStatus.REFUND_PENDING
                    || !Objects.equals(payment.getRefundRequestedAt(), attempt.requestedAt())) {
                return;
            }

            payment.revertRefundRequest();
            eventPublisher.publishEvent(new AuditLogEvent(
                    organizationId,
                    userId,
                    "PAYMENT_REFUND_FAILED",
                    "Payment",
                    payment.getId(),
                    "포트원 취소 실패로 환불 요청 취소"
            ));
        });
    }

    // 취소가 확인된 결제만 별도 트랜잭션에서 완료한다.
    private PaymentRes finishRefund(
            RefundAttempt attempt,
            PortOnePaymentGateway.PaymentDetails verified,
            Long organizationId,
            Long userId
    ) {
        return transactionTemplate.execute(status -> {
            Payment payment = paymentRepository.findByIdForUpdate(attempt.id())
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

            Subscription subscription = subscriptionRepository
                    .findByIdForUpdate(payment.getSubscription().getId())
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

            if (!subscription.getOrganization().getId().equals(organizationId)) {
                throw new ApiException(ErrorCode.NOT_FOUND);
            }

            verifyPortOnePayment(payment, verified);

            // 웹훅이 먼저 환불을 완료했다면 중복 반영하지 않는다.
            if (payment.getStatus() == PaymentStatus.REFUNDED) {
                return new PaymentRes(payment);
            }

            if (payment.getStatus() != PaymentStatus.REFUND_PENDING
                    || !"CANCELLED".equals(verified.status())) {
                throw new ApiException(ErrorCode.INVALID_STATE);
            }

            Long actorId = payment.getRefundRequestedBy() != null
                    ? payment.getRefundRequestedBy()
                    : userId;

            return completeRefund(
                    payment,
                    subscription,
                    organizationId,
                    actorId,
                    "환불 API에서 포트원 취소 확인"
            );
        });
    }

    // 환불 완료 직전에 결제 ID와 금액을 다시 검증한다.
    private void verifyPortOnePayment(
            Payment payment,
            PortOnePaymentGateway.PaymentDetails verifiedPayment
    ) {
        if (verifiedPayment == null
                || !payment.getPaymentId().equals(verifiedPayment.paymentId())
                || verifiedPayment.amount() == null
                || payment.getAmount().compareTo(verifiedPayment.amount()) != 0) {
            throw new ApiException(
                    ErrorCode.INVALID_STATE,
                    "포트원 결제 정보 검증에 실패했습니다"
            );
        }
    }

    // 포트원 웹훅에서 취소가 확인되면 대기 중인 환불을 완료한다.
    @Transactional(noRollbackFor = PaymentVerificationMismatchException.class)
    public void completePendingRefund(
            String paymentId,
            PortOnePaymentGateway.PaymentDetails verifiedPayment
    ) {
        Payment payment = paymentRepository
                .findByPaymentIdForUpdate(paymentId)
                .orElse(null);

        if (payment == null || payment.getStatus() == PaymentStatus.REFUNDED) {
            return;
        }

        // 앱에서 요청한 환불과 포트원에서 직접 취소한 결제를 처리한다.
        if (payment.getStatus() != PaymentStatus.REFUND_PENDING
                && payment.getStatus() != PaymentStatus.PAID) {
            return;
        }

        if (verifiedPayment == null
                || !paymentId.equals(verifiedPayment.paymentId())
                || verifiedPayment.amount() == null
                || payment.getAmount().compareTo(verifiedPayment.amount()) != 0) {
            throw new PaymentVerificationMismatchException(
                    "환불 웹훅의 포트원 결제 정보가 일치하지 않습니다"
            );
        }

        if (!"CANCELLED".equals(verifiedPayment.status())) {
            return;
        }

        Subscription subscription = subscriptionRepository
                .findByIdForUpdate(payment.getSubscription().getId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        // 과거 결제 취소로 현재 이용 중인 구독이 해지되는 것을 방지한다.
        if (payment.getStatus() == PaymentStatus.PAID) {
            if (payment.getPaidAt() == null
                    || subscription.getCurrentPeriodStart() == null
                    || !payment.getPaidAt().equals(
                    subscription.getCurrentPeriodStart()
            )) {
                throw new PaymentVerificationMismatchException(
                        "현재 구독 기간과 다른 결제의 취소입니다. 수동 확인이 필요합니다"
                );
            }
        }

        boolean endedWhileRefundPending = payment.getStatus() == PaymentStatus.REFUND_PENDING
                && subscription.getStatus() == SubscriptionStatus.CANCELLED;

        if (!endedWhileRefundPending
                && subscription.getStatus() != SubscriptionStatus.ACTIVE
                && subscription.getStatus() != SubscriptionStatus.CANCEL_SCHEDULED) {
            throw new PaymentVerificationMismatchException(
                    "현재 구독 상태에서 환불 반영을 확인해야 합니다"
            );
        }

        Long actorId = payment.getRefundRequestedBy() != null
                ? payment.getRefundRequestedBy()
                : payment.getCreatedBy().getId();

        completeRefund(
                payment,
                subscription,
                subscription.getOrganization().getId(),
                actorId,
                "포트원 웹훅에서 취소 확인"
        );
    }

    // 결제와 구독 상태를 변경하고 감사 로그를 발행한다.
    private PaymentRes completeRefund(
            Payment payment,
            Subscription subscription,
            Long organizationId,
            Long userId,
            String reason
    ) {
        SubscriptionStatus previousStatus = subscription.getStatus();

        payment.markRefunded(LocalDateTime.now(clock));
        subscription.cancelByRefund();

        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "PAYMENT_REFUNDED",
                "Payment",
                payment.getId(),
                reason + " 후 전액 환불 완료"
        ));

        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "SUBSCRIPTION_CANCELLED",
                "Subscription",
                subscription.getId(),
                "전액 환불로 구독 상태 변경: "
                        + previousStatus + " → " + subscription.getStatus()
        ));

        return new PaymentRes(payment);
    }

    // 트랜잭션 밖에서 사용할 환불 요청 정보를 보관한다.
    private record RefundAttempt(
            Long id,
            String paymentId,
            BigDecimal amount,
            String reason,
            Long userId,
            LocalDateTime requestedAt
    ) {
        // 확정 실패 뒤 새로 요청하면 요청 시각이 달라져 새 키 사용
        String requestKey() {
            return paymentId + ":" + requestedAt;
        }
    }
}