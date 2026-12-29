package com.foodlogistics.subscription.billing;

import com.foodlogistics.subscription.portone.PortOneWebhookPayload;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.subscription.portone.PortOnePaymentGateway;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.ResourceAccessException;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

@SpringBootTest(properties = {
        "JWT_SECRET=0123456789012345678901234567890123456789012345678901234567890123"
})
@Transactional
class PaymentWebhookServiceTest {

    @Autowired
    private PaymentWebhookService paymentWebhookService;

    @Autowired
    private PaymentWebhookEventRepository webhookEventRepository;

    @MockitoBean
    private PaymentRepository paymentRepository;

    @MockitoBean
    private PortOnePaymentGateway portOnePaymentGateway;

    @Test
    void portOneLookupFailureDoesNotRecordWebhook() {
        String paymentId = "payment-lookup-failure";
        String eventId = "event-lookup-failure";

        given(paymentRepository.findByPaymentId(paymentId))
                .willReturn(Optional.of(mock(Payment.class)));

        given(portOnePaymentGateway.getPayment(paymentId))
                .willThrow(new ResourceAccessException("응답 시간 초과"));

        PortOneWebhookPayload payload = new PortOneWebhookPayload(
                "Transaction.Paid",
                OffsetDateTime.now(),
                new PortOneWebhookPayload.Data(
                        "store-test", paymentId, "transaction-test", null
                )
        );

        assertThatThrownBy(() -> paymentWebhookService.process(eventId, payload))
                .isInstanceOfSatisfying(ApiException.class, error ->
                        assertThat(error.getErrorCode())
                                .isEqualTo(ErrorCode.PAYMENT_SERVICE_UNAVAILABLE)
                );

        assertThat(webhookEventRepository.existsByEventId(eventId)).isFalse();
    }

    @Test
    void duplicateEventIsIgnored() {
        String eventId = "event-duplicate-test";

        webhookEventRepository.saveAndFlush(PaymentWebhookEvent.create(
                eventId,
                "Transaction.Paid",
                "payment-1",
                LocalDateTime.now()
        ));

        PortOneWebhookPayload payload = new PortOneWebhookPayload(
                "Transaction.Paid",
                OffsetDateTime.now(),
                new PortOneWebhookPayload.Data(
                        "store-test",
                        "payment-1",
                        "transaction-1",
                        null
                )
        );

        paymentWebhookService.process(eventId, payload);

        assertThat(webhookEventRepository.count()).isEqualTo(1);
    }
}