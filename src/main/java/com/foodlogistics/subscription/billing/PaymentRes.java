package com.foodlogistics.subscription.billing;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record PaymentRes(
        Long id,
        String paymentId,
        BigDecimal amount,
        PaymentStatus status,
        LocalDateTime paidAt
) {
    public PaymentRes(Payment payment) {
        this(
                payment.getId(),
                payment.getPaymentId(),
                payment.getAmount(),
                payment.getStatus(),
                payment.getPaidAt()
        );
    }
}
