package com.foodlogistics.subscription.portone;

import com.standardwebhooks.Webhook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PortOneWebhookVerifierTest {

    private static final String WEBHOOK_SECRET = "whsec_dGVzdC1zZWNyZXQ=";

    private PortOneWebhookVerifier verifier;
    private PortOneProperties properties;

    @BeforeEach
    void setUp() {
        properties = new PortOneProperties();
        properties.setWebhookSecret(WEBHOOK_SECRET);
        verifier = new PortOneWebhookVerifier(properties);
    }

    @Test
    void validSignatureReturnsTrue() throws Exception {
        String rawBody = """
                {"type":"Transaction.Paid","data":{"paymentId":"payment-1"}}
                """;
        HttpHeaders headers = createSignedHeaders(rawBody);

        assertThat(verifier.verify(rawBody, headers)).isTrue();
    }

    @Test
    void changedBodyReturnsFalse() throws Exception {
        String signedBody = """
                {"type":"Transaction.Paid","data":{"paymentId":"payment-1"}}
                """;
        HttpHeaders headers = createSignedHeaders(signedBody);
        String changedBody = """
                {"type":"Transaction.Failed","data":{"paymentId":"payment-1"}}
                """;

        assertThat(verifier.verify(changedBody, headers)).isFalse();
    }

    @Test
    void missingSignatureHeaderReturnsFalse() {
        HttpHeaders headers = new HttpHeaders();
        headers.set("webhook-id", "event-1");
        headers.set("webhook-timestamp", Long.toString(Instant.now().getEpochSecond()));

        assertThat(verifier.verify("{}", headers)).isFalse();
    }

    @Test
    void missingSecretThrowsConfigurationError() {
        properties.setWebhookSecret("");

        assertThatThrownBy(() -> verifier.verify("{}", new HttpHeaders()))
                .isInstanceOf(IllegalStateException.class);
    }

    private HttpHeaders createSignedHeaders(String rawBody) throws Exception {
        String eventId = "event-test-1";
        long timestamp = Instant.now().getEpochSecond();
        String signature = new Webhook(WEBHOOK_SECRET)
                .sign(eventId, timestamp, rawBody);

        HttpHeaders headers = new HttpHeaders();
        headers.set("webhook-id", eventId);
        headers.set("webhook-timestamp", Long.toString(timestamp));
        headers.set("webhook-signature", signature);
        return headers;
    }
}