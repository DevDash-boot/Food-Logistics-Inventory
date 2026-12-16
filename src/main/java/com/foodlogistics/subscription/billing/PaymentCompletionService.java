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

        // 웹훅 트랜잭션에서 앞선 읽기가 만든 스냅샷 대신 최신 구독 상태를 잠금과 함께 읽는다.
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
            }
            // 이미 결제 완료된 건은 구독 상태가 후속 전이됐더라도 재처리하지 않는다.
            return subscription;
        }

        if (payment.getStatus() != PaymentStatus.READY) {
            throw new PaymentVerificationMismatchException(
                    "포트원은 결제 완료지만 DB 결제 상태는 " + payment.getStatus() + "입니다"
            );
        }
        if (subscription.getStatus() != SubscriptionStatus.PENDING) {
            throw new PaymentVerificationMismatchException(
                    "결제 완료를 반영할 수 없는 구독 상태입니다: " + subscription.getStatus()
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

        subscription.activate(verifiedPayment.paidAt());

        eventPublisher.publishEvent(new AuditLogEvent(
                subscription.getOrganization().getId(),
                payment.getCreatedBy().getId(),
                "SUBSCRIPTION_ACTIVATED",
                "Subscription",
                subscription.getId(),
                "구독 상태: PENDING → ACTIVE"
        ));

        return subscription;
    }
}
