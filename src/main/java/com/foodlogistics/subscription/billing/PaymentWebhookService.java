package com.foodlogistics.subscription.billing;

import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.subscription.portone.PortOnePaymentGateway;
import com.foodlogistics.subscription.portone.PortOneWebhookPayload;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClientException;

import java.time.Clock;
import java.time.LocalDateTime;
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentWebhookService {

    private final PaymentWebhookEventRepository webhookEventRepository;
    private final PaymentRepository paymentRepository;
    private final PortOnePaymentGateway portOnePaymentGateway;
    private final TransactionTemplate transactionTemplate;
    private final ApplicationEventPublisher eventPublisher;
    private final PaymentCompletionService paymentCompletionService;
    private final PaymentRefundService paymentRefundService;
    private final Clock clock;

    public void process(String eventId, PortOneWebhookPayload payload) {
        if (eventId == null || eventId.isBlank() || payload == null || payload.type() == null) {
            throw new IllegalArgumentException("웹훅 이벤트 정보가 올바르지 않습니다");
        }
        if (webhookEventRepository.existsByEventId(eventId)) {
            return;
        }
        String paymentId = payload.data() == null ? null : payload.data().paymentId();
        if (paymentId == null || paymentRepository.findByPaymentId(paymentId).isEmpty()) {
            transactionTemplate.executeWithoutResult(status -> {
                if (webhookEventRepository.existsByEventId(eventId)) {
                    return;
                }
                webhookEventRepository.save(PaymentWebhookEvent.create(
                        eventId,
                        payload.type(),
                        paymentId,
                        LocalDateTime.now(clock)
                ));
            });
            return;
        }
        PortOnePaymentGateway.PaymentDetails verifiedPayment;
        try {
            verifiedPayment = portOnePaymentGateway.getPayment(paymentId);
        } catch (RestClientException e) {
            // 조회 실패 시 이벤트를 저장하지 않아 웹훅 재시도를 허용한다.
            log.warn("포트원 웹훅 결제 조회 실패. eventId={}, errorType={}",
                    eventId, e.getClass().getSimpleName());

            throw new ApiException(ErrorCode.PAYMENT_SERVICE_UNAVAILABLE);
        }
        transactionTemplate.executeWithoutResult(status -> {
            if (webhookEventRepository.existsByEventId(eventId)) {
                return;
            }
            if (verifiedPayment != null) {
                try {
                    synchronizePayment(paymentId, verifiedPayment);
                } catch (PaymentVerificationMismatchException e) {
                    log.warn(
                            "웹훅 결제 검증 불일치로 상태 변경 없이 이벤트를 처리합니다. eventId={}, paymentId={}, reason={}",
                            eventId,
                            paymentId,
                            e.getMessage()
                    );
                }
            }

            webhookEventRepository.save(PaymentWebhookEvent.create(
                    eventId,
                    payload.type(),
                    paymentId,
                    LocalDateTime.now(clock)
            ));
        });
    }

    private void synchronizePayment(String paymentId, PortOnePaymentGateway.PaymentDetails verifiedPayment) {
        if (!paymentId.equals(verifiedPayment.paymentId())) {
            throw new PaymentVerificationMismatchException(
                    "포트원 결제 ID가 웹훅 결제 ID와 일치하지 않습니다"
            );
        }
        if ("PAID".equals(verifiedPayment.status())) {
            paymentCompletionService.completePaidPayment(paymentId, verifiedPayment);
            return;
        }
        if ("CANCELLED".equals(verifiedPayment.status())) {
            paymentRefundService.completePendingRefund(paymentId, verifiedPayment);
            return;
        }
        Payment payment = paymentRepository.findByPaymentIdForUpdate(paymentId).orElse(null);
        if (payment == null) {
            return;
        }
        if (verifiedPayment.amount() == null
                || payment.getAmount().compareTo(verifiedPayment.amount()) != 0) {
            throw new PaymentVerificationMismatchException(
                    "포트원 결제 금액이 저장된 금액과 일치하지 않습니다"
            );
        }
        if ("FAILED".equals(verifiedPayment.status())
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
