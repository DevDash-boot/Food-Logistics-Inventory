package com.foodlogistics.subscription.portone;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

@Component
@RequiredArgsConstructor
public class PortOneRestClientGateway implements PortOnePaymentGateway{

    private final RestClient portOneRestClient;
    private final PortOneProperties properties;

    @Override
    public BillingKeyDetails getBillingKeyDetails(String billingKey) {
        PortOneBillingKeyResponse response = portOneRestClient.get()
                .uri("/billing-keys/{billingKey}", billingKey)
                .retrieve()
                .body(PortOneBillingKeyResponse.class);

        if (response == null || !"ISSUED".equals(response.status())) {
            throw new IllegalStateException("사용할 수 있는 포트원 빌링키가 아닙니다");
        }

        String methodLabel = "PORTONE";
        if (response.methods() != null && !response.methods().isEmpty()) {
            String type = response.methods().getFirst().type();
            if (type != null && type.startsWith("BillingKeyPaymentMethod")) {
                methodLabel = type.substring("BillingKeyPaymentMethod".length());
            }
        }
        return new BillingKeyDetails(methodLabel);
    }

    @Override
    public void requestBillingPayment(String billingKey, String paymentId, String orderName, String customerId, String customerName, BigDecimal amount, String currency) {
        PortOneBillingPaymentRequest request = new PortOneBillingPaymentRequest(
                properties.getStoreId(),
                billingKey,
                properties.getChannelKey(),
                orderName,
                new PortOneBillingPaymentRequest.Customer(
                        customerId,
                        new PortOneBillingPaymentRequest.CustomerName(customerName)
                ),
                new PortOneBillingPaymentRequest.Amount(amount.longValueExact()),
                currency
        );
        portOneRestClient.post()
                .uri("/payments/{paymentId}/billing-key", paymentId)
                .body(request)
                .retrieve()
                .toBodilessEntity();
    }

    @Override
    public PaymentDetails getPayment(String paymentId) {
        PortOnePaymentResponse response = portOneRestClient.get()
                .uri("/payments/{paymentId}", paymentId)
                .retrieve()
                .body(PortOnePaymentResponse.class);
        if (response == null) {
            throw new IllegalStateException("포트원 결제 조회 결과가 비어있습니다");
        }

        BigDecimal verifiedAmount = response.amount() == null
                ? null
                : BigDecimal.valueOf(response.amount().total());
        OffsetDateTime paidAt = response.paidAt();

        return new PaymentDetails(
                response.id(),
                response.status(),
                verifiedAmount,
                paidAt == null ? null : paidAt.toLocalDateTime()
        );
    }

    @Override
    public CancellationDetails cancelPayment(String paymentId, String reason) {
        PortOneCancelPaymentResponse response = portOneRestClient.post()
                .uri("/payments/{paymentId}/cancel", paymentId)
                .body(new PortOneCancelPaymentRequest(properties.getStoreId(), reason))
                .retrieve()
                .body(PortOneCancelPaymentResponse.class);

        if (response == null || response.cancellation() == null) {
            throw new IllegalStateException("포트원 결제 취소 결과가 비어있습니다");
        }

        return new CancellationDetails(response.cancellation().status());
    }

    private record PortOneCancelPaymentRequest(String storeId, String reason) {
    }

    private record PortOneCancelPaymentResponse(PortOneCancellationResponse cancellation) {
    }

    private record PortOneCancellationResponse(String status) {
    }

    private record PortOneBillingKeyResponse(String status, List<PortOneBillingKeyMethodResponse> methods) {
    }

    private record PortOneBillingKeyMethodResponse(String type) {
    }

    private record PortOnePaymentResponse(String id, String status, PortOnePaymentAmountResponse amount, OffsetDateTime paidAt) {
    }

    private record PortOnePaymentAmountResponse(long total) {
    }


}
