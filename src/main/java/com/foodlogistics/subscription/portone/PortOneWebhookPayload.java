package com.foodlogistics.subscription.portone;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.OffsetDateTime;

@JsonIgnoreProperties(ignoreUnknown = true)
public record PortOneWebhookPayload(String type, OffsetDateTime timestamp, Data data) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Data(
            String storeId,
            String paymentId,
            String transactionId,
            String billingKey

    ) {
    }
}
