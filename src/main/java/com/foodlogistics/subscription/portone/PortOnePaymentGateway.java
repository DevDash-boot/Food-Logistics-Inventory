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

    CancellationDetails cancelPayment(String paymentId, String reason);
    record CancellationDetails(String status) {
    }
}
