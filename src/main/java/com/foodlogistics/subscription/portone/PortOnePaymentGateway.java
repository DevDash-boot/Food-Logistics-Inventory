package com.foodlogistics.subscription.portone;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public interface PortOnePaymentGateway {

    BillingKeyDetails getBillingKeyDetails(String billingKey);

    void requestBillingPayment(
            String billingKey,
            String paymentId,
            String orderName,
            String customerId,
            String customerName,
            BigDecimal amount,
            String currency
    );
    PaymentDetails getPayment(String paymentId);
    record BillingKeyDetails(String methodLabel) {
    }
    record PaymentDetails(String paymentId, String status, BigDecimal amount, LocalDateTime paidAt) {
    }

    // requestKey는 환불 요청 한 건의 고정값. 같은 값이면 포트원이 한 번만 취소
    CancellationDetails cancelPayment(String paymentId, String reason, String requestKey);
    record CancellationDetails(String status) {
    }
}
