package com.foodlogistics.subscription.billing;

import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.subscription.portone.PortOnePaymentGateway;
import com.foodlogistics.subscription.portone.PortOneWebhookPayload;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class PaymentWebhookService {

    private final PaymentWebhookEventRepository webhookEventRepository;
    private final PaymentRepository paymentRepository;
    private final PortOnePaymentGateway portOnePaymentGateway;
    private final TransactionTemplate transactionTemplate;
    private final ApplicationEventPublisher eventPublisher;

    public void process(String eventId, PortOneWebhookPayload payload) {
        if (eventId == null || eventId.isBlank() || payload == null || payload.type() == null) {
            throw new IllegalArgumentException("웹훅 이벤트 정보가 올바르지 않습니다");
        }
        if (webhookEventRepository.existsByEventId(eventId)) {
            return;
        }

        String paymentId = payload.data() == null ? null : payload.data().paymentId();
        PortOnePaymentGateway.PaymentDetails verifiedPayment =
                paymentId == null ? null : portOnePaymentGateway.getPayment(paymentId);
        transactionTemplate.executeWithoutResult(status -> {
            if (webhookEventRepository.existsByEventId(eventId)) {
                return;
            }
            if (verifiedPayment != null) {
                synchronizePayment(paymentId, verifiedPayment);
            }

            webhookEventRepository.save(PaymentWebhookEvent.create(
                    eventId,
                    payload.type(),
                    paymentId,
                    LocalDateTime.now()
            ));
        });
    }

    private void synchronizePayment(String paymentId, PortOnePaymentGateway.PaymentDetails verifiedPayment) {
        if (!paymentId.equals(verifiedPayment.paymentId())) {
            throw new IllegalStateException("포트원 결제 ID가 웹훅 결제 ID와 일치하지 않습니다");
        }
        Payment payment = paymentRepository.findByPaymentId(paymentId).orElse(null);
        if (payment == null) {
            return;
        }
        if (verifiedPayment.amount() == null
                || payment.getAmount().compareTo(verifiedPayment.amount()) != 0) {
            throw new IllegalStateException("포트원 결제 금액이 저장된 금액과 일치하지 않습니다");
        }
        if ("PAID".equals(verifiedPayment.status())) {
            if (payment.getStatus() == PaymentStatus.READY) {
                payment.markPaid(verifiedPayment.amount(), verifiedPayment.paidAt());

                eventPublisher.publishEvent(new AuditLogEvent(
                        payment.getSubscription().getOrganization().getId(),
                        payment.getCreatedBy().getId(),
                        "PAYMENT_PAID",
                        "Payment",
                        payment.getId(),
                        "웹훅으로 결제 완료 처리: " + verifiedPayment.amount()
                ));
            }

            if (payment.getStatus() == PaymentStatus.PAID
                    && payment.getSubscription().getStatus() == SubscriptionStatus.PENDING) {
                payment.getSubscription().activate(verifiedPayment.paidAt());

                eventPublisher.publishEvent(new AuditLogEvent(
                        payment.getSubscription().getOrganization().getId(),
                        payment.getCreatedBy().getId(),
                        "SUBSCRIPTION_ACTIVATED",
                        "Subscription",
                        payment.getSubscription().getId(),
                        "웹훅으로 구독 상태 변경: PENDING → ACTIVE"
                ));
            }
        } else if ("FAILED".equals(verifiedPayment.status())
                && payment.getStatus() == PaymentStatus.READY) {
            payment.markFailed("포트원 결제 실패");

            eventPublisher.publishEvent(new AuditLogEvent(
                    payment.getSubscription().getOrganization().getId(),
                    payment.getCreatedBy().getId(),
                    "PAYMENT_FAILED",
                    "Payment",
                    payment.getId(),
                    "웹훅으로 결제 실패 처리"
            ));
        }
    }
}
