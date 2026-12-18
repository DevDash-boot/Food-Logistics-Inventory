package com.foodlogistics.subscription.billing;

public class PaymentVerificationMismatchException extends RuntimeException {

    public PaymentVerificationMismatchException(String message) {
        super(message);
    }
}