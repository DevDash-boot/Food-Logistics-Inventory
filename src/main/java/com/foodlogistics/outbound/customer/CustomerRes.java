package com.foodlogistics.outbound.customer;

public class CustomerRes {

    // 출고처 응답
    public record CustomerDto(Long id, String code, String name, String address, boolean active) {
        public CustomerDto(Customer customer) {
            this(customer.getId(), customer.getCode(), customer.getName(), customer.getAddress(), customer.isActive());
        }
    }
}
