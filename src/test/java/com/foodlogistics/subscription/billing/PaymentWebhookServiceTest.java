package com.foodlogistics.subscription.billing;

import com.foodlogistics.subscription.portone.PortOneWebhookPayload;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "JWT_SECRET=0123456789012345678901234567890123456789012345678901234567890123"
})
@Transactional
class PaymentWebhookServiceTest {

    @Autowired
    private PaymentWebhookService paymentWebhookService;

    @Autowired
    private PaymentWebhookEventRepository webhookEventRepository;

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