package com.foodlogistics.subscription.portone;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;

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
            throw new ApiException(ErrorCode.INVALID_STATE, "사용할 수 있는 포트원 빌링키가 아닙니다");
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
                toKoreaLocalDateTime(paidAt)
        );
    }

    @Override
    public CancellationDetails cancelPayment(String paymentId, String reason, String requestKey) {
        // 같은 환불 요청의 재시도에는 동일한 멱등 키를 사용한다.
        String idempotencyKey = UUID.nameUUIDFromBytes(
                ("refund:" + requestKey).getBytes(StandardCharsets.UTF_8)
        ).toString();

        PortOneCancelPaymentResponse response = portOneRestClient.post()
                .uri("/payments/{paymentId}/cancel", paymentId)
                .header("Idempotency-Key", "\"" + idempotencyKey + "\"")
                .body(new PortOneCancelPaymentRequest(
                        properties.getStoreId(), reason
                ))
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

    // 포트원 결제 시각을 한국 시간으로 변환한다.
    static LocalDateTime toKoreaLocalDateTime(OffsetDateTime paidAt) {
        if (paidAt == null) {
            return null;
        }

        return paidAt.atZoneSameInstant(ZoneId.of("Asia/Seoul"))
                .toLocalDateTime();
    }
}
