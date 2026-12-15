package com.foodlogistics.subscription.portone;

public record PortOneBillingPaymentRequest(
        String storeId,
        String billingKey,
        String channelKey,
        String orderName,
        Customer customer,
        Amount amount,
        String currency
) {
    public record Customer(String id, CustomerName name) {
    }
    public record CustomerName(String full) {
    }
    public record Amount(long total) {
    }
}
