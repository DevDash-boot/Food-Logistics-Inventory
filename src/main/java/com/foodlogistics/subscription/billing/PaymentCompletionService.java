package com.foodlogistics.subscription.billing;

import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.subscription.portone.PortOnePaymentGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PaymentCompletionService {

    private final PaymentRepository paymentRepository;
    private final ApplicationEventPublisher eventPublisher;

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

        if (payment.getStatus() == PaymentStatus.READY) {
            payment.markPaid(verifiedPayment.amount(), verifiedPayment.paidAt());

            eventPublisher.publishEvent(new AuditLogEvent(
                    subscription.getOrganization().getId(),
                    payment.getCreatedBy().getId(),
                    "PAYMENT_PAID",
                    "Payment",
                    payment.getId(),
                    "구독 결제 완료: " + verifiedPayment.amount()
            ));
        }

        if (payment.getStatus() == PaymentStatus.PAID
                && subscription.getStatus() == SubscriptionStatus.PENDING) {
            subscription.activate(verifiedPayment.paidAt());

            eventPublisher.publishEvent(new AuditLogEvent(
                    subscription.getOrganization().getId(),
                    payment.getCreatedBy().getId(),
                    "SUBSCRIPTION_ACTIVATED",
                    "Subscription",
                    subscription.getId(),
                    "구독 상태: PENDING → ACTIVE"
            ));
        }

        if (payment.getStatus() != PaymentStatus.PAID
                || subscription.getStatus() != SubscriptionStatus.ACTIVE) {
            throw new IllegalStateException("결제와 구독 상태를 완료 처리할 수 없습니다");
        }

        return subscription;
    }
}