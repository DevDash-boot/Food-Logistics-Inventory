package com.foodlogistics.subscription.billing;

import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.subscription.portone.PortOnePaymentGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class PaymentRefundService {

    private final PaymentRepository paymentRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final PortOnePaymentGateway portOnePaymentGateway;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public PaymentRes refund(Long paymentId, Long organizationId, Long userId, String reason) {
        Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        Subscription subscription = subscriptionRepository
                .findByIdForUpdate(payment.getSubscription().getId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        if (!subscription.getOrganization().getId().equals(organizationId)) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }
        if (payment.getStatus() == PaymentStatus.REFUND_PENDING) {
            PortOnePaymentGateway.PaymentDetails currentPayment =
                    portOnePaymentGateway.getPayment(payment.getPaymentId());
            verifyPortOnePayment(payment, currentPayment);
            if ("CANCELLED".equals(currentPayment.status())) {
                return completeRefund(payment, subscription, organizationId, userId, reason);
            }
            throw new ApiException(ErrorCode.DUPLICATE_REQUEST, "환불 처리가 진행 중입니다");
        }
        if (payment.getStatus() != PaymentStatus.PAID || payment.getRefundedAmount().signum() > 0) {
            throw new ApiException(ErrorCode.CONFLICT, "환불할 수 있는 결제 상태가 아닙니다");
        }
        LocalDateTime now = LocalDateTime.now();
        if (payment.getPaidAt() == null || now.isAfter(payment.getPaidAt().plusDays(7))) {
            throw new ApiException(ErrorCode.CONFLICT, "결제 후 7일이 지나 환불할 수 없습니다");
        }
        LocalDateTime lastUse = subscription.getLastBusinessMutationAt();
        if (lastUse != null && !lastUse.isBefore(payment.getPaidAt())) {
            throw new ApiException(ErrorCode.CONFLICT, "결제 후 업무 기능을 사용해 환불할 수 없습니다");
        }
        if (subscription.getStatus() != SubscriptionStatus.ACTIVE
                && subscription.getStatus() != SubscriptionStatus.CANCEL_SCHEDULED) {
            throw new ApiException(ErrorCode.INVALID_STATE, "현재 구독 상태에서는 환불할 수 없습니다");
        }
        PortOnePaymentGateway.PaymentDetails currentPayment =
                portOnePaymentGateway.getPayment(payment.getPaymentId());
        verifyPortOnePayment(payment, currentPayment);
        if ("CANCELLED".equals(currentPayment.status())) {
            return completeRefund(payment, subscription, organizationId, userId, reason);
        }
        if (!"PAID".equals(currentPayment.status())) {
            throw new ApiException(ErrorCode.INVALID_STATE, "포트원 결제가 환불 가능한 상태가 아닙니다");
        }
        PortOnePaymentGateway.CancellationDetails cancellation =
                portOnePaymentGateway.cancelPayment(payment.getPaymentId(), reason);
        if ("FAILED".equals(cancellation.status())) {
            throw new ApiException(ErrorCode.CONFLICT, "포트원 결제 취소에 실패했습니다");
        }
        if ("REQUESTED".equals(cancellation.status())) {
            payment.markRefundPending();
            eventPublisher.publishEvent(new AuditLogEvent(
                    organizationId,
                    userId,
                    "PAYMENT_REFUND_REQUESTED",
                    "Payment",
                    payment.getId(),
                    "포트원에 전액 환불 요청을 접수했습니다"
            ));
            return new PaymentRes(payment);
        }
        if (!"SUCCEEDED".equals(cancellation.status())) {
            throw new ApiException(ErrorCode.INVALID_STATE, "포트원 결제 취소 결과를 확인할 수 없습니다");
        }

        PortOnePaymentGateway.PaymentDetails cancelledPayment =
                portOnePaymentGateway.getPayment(payment.getPaymentId());
        verifyPortOnePayment(payment, cancelledPayment);
        if (!"CANCELLED".equals(cancelledPayment.status())) {
            payment.markRefundPending();
            eventPublisher.publishEvent(new AuditLogEvent(
                    organizationId,
                    userId,
                    "PAYMENT_REFUND_REQUESTED",
                    "Payment",
                    payment.getId(),
                    "포트원 취소 요청 후 결과 확인 대기"
            ));
            return new PaymentRes(payment);
        }

        return completeRefund(payment, subscription, organizationId, userId, reason);
    }

    private void verifyPortOnePayment(Payment payment, PortOnePaymentGateway.PaymentDetails verifiedPayment) {
        if (verifiedPayment == null || !payment.getPaymentId().equals(verifiedPayment.paymentId())
                || verifiedPayment.amount() == null || payment.getAmount().compareTo(verifiedPayment.amount()) != 0) {
            throw new ApiException(ErrorCode.INVALID_STATE, "포트원 결제 정보 검증에 실패했습니다");
        }
    }

    @Transactional(noRollbackFor = PaymentVerificationMismatchException.class)
    public void completePendingRefund(String paymentId, PortOnePaymentGateway.PaymentDetails verifiedPayment) {
        Payment payment = paymentRepository.findByPaymentIdForUpdate(paymentId).orElse(null);
        if (payment == null || payment.getStatus() == PaymentStatus.REFUNDED) {
            return;
        }
        if (payment.getStatus() != PaymentStatus.REFUND_PENDING) {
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
        Subscription subscription = subscriptionRepository.findByIdForUpdate(payment.getSubscription().getId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        completeRefund(payment, subscription, subscription.getOrganization().getId(),
                payment.getCreatedBy().getId(), "포트원 웹훅 환불 완료");
    }

    private PaymentRes completeRefund(
            Payment payment,
            Subscription subscription,
            Long organizationId,
            Long userId,
            String reason
    ) {
        SubscriptionStatus previousStatus = subscription.getStatus();

        payment.markRefunded(LocalDateTime.now());
        subscription.cancelByRefund();

        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "PAYMENT_REFUNDED",
                "Payment",
                payment.getId(),
                "포트원 취소 확인 후 전액 환불 완료"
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
}
