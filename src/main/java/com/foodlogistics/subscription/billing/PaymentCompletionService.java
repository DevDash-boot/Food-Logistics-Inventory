package com.foodlogistics.subscription.billing;

import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.subscription.portone.PortOnePaymentGateway;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PaymentCompletionService {

    private final PaymentRepository paymentRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final EntityManager entityManager;

    @Transactional(noRollbackFor = PaymentVerificationMismatchException.class)
    public Subscription completePaidPayment(
            String paymentId,
            PortOnePaymentGateway.PaymentDetails verifiedPayment
    ) {
        if (paymentId == null
                || verifiedPayment == null
                || !paymentId.equals(verifiedPayment.paymentId())) {
            throw new PaymentVerificationMismatchException("검증된 포트원 결제 ID가 일치하지 않습니다");
        }

        Payment payment = paymentRepository.findByPaymentIdForUpdate(paymentId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));

        if (verifiedPayment.amount() == null
                || payment.getAmount().compareTo(verifiedPayment.amount()) != 0
                || verifiedPayment.paidAt() == null) {
            throw new PaymentVerificationMismatchException("포트원 결제 금액 또는 시각 검증에 실패했습니다");
        }

        Subscription subscription = payment.getSubscription();


        entityManager.refresh(subscription, LockModeType.PESSIMISTIC_WRITE);

        if (payment.getStatus() == PaymentStatus.PAID) {
            if (subscription.getStatus() == SubscriptionStatus.PENDING) {
                subscription.activate(verifiedPayment.paidAt());
                eventPublisher.publishEvent(new AuditLogEvent(
                        subscription.getOrganization().getId(),
                        payment.getCreatedBy().getId(),
                        "SUBSCRIPTION_ACTIVATED",
                        "Subscription",
                        subscription.getId(),
                        "구독 상태: PENDING → ACTIVE"
                ));
            } else if ((subscription.getStatus() == SubscriptionStatus.ACTIVE
                    || subscription.getStatus() == SubscriptionStatus.PAST_DUE
                    || subscription.getStatus() == SubscriptionStatus.CANCEL_SCHEDULED)
                    && subscription.getCurrentPeriodEnd() != null
                    && !subscription.getCurrentPeriodEnd().isAfter(verifiedPayment.paidAt())) {
                SubscriptionStatus previousStatus = subscription.getStatus();
                subscription.completeRenewal(verifiedPayment.paidAt());
                eventPublisher.publishEvent(new AuditLogEvent(
                        subscription.getOrganization().getId(),
                        payment.getCreatedBy().getId(),
                        "SUBSCRIPTION_RENEWED",
                        "Subscription",
                        subscription.getId(),
                        "구독 갱신: " + previousStatus + " → " + subscription.getStatus()
                ));
            }

            return subscription;
        }

        if (payment.getStatus() != PaymentStatus.READY) {
            throw new PaymentVerificationMismatchException(
                    "포트원은 결제 완료지만 DB 결제 상태는 " + payment.getStatus() + "입니다"
            );
        }

        SubscriptionStatus previousStatus = subscription.getStatus();
        boolean initialPayment = previousStatus == SubscriptionStatus.PENDING;
        // 갱신 결제 요청 중 해지를 예약해도 이미 나간 결제는 기록한다.
        boolean renewalPayment = previousStatus == SubscriptionStatus.ACTIVE
                || previousStatus == SubscriptionStatus.PAST_DUE
                || previousStatus == SubscriptionStatus.CANCEL_SCHEDULED;

        if (!initialPayment && !renewalPayment) {
            throw new PaymentVerificationMismatchException(
                    "결제 완료를 반영할 수 없는 구독 상태입니다: " + previousStatus
            );
        }

        payment.markPaid(verifiedPayment.amount(), verifiedPayment.paidAt());

        eventPublisher.publishEvent(new AuditLogEvent(
                subscription.getOrganization().getId(),
                payment.getCreatedBy().getId(),
                "PAYMENT_PAID",
                "Payment",
                payment.getId(),
                "구독 결제 완료: " + verifiedPayment.amount()
        ));

        if (initialPayment) {
            subscription.activate(verifiedPayment.paidAt());
        } else {
            subscription.completeRenewal(verifiedPayment.paidAt());
        }

        eventPublisher.publishEvent(new AuditLogEvent(
                subscription.getOrganization().getId(),
                payment.getCreatedBy().getId(),
                initialPayment ? "SUBSCRIPTION_ACTIVATED" : "SUBSCRIPTION_RENEWED",
                "Subscription",
                subscription.getId(),
                "구독 상태: " + previousStatus + " → " + subscription.getStatus()
        ));

        return subscription;
    }
}
