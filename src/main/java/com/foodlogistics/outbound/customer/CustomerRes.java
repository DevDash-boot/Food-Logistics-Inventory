package com.foodlogistics.outbound.customer;

import lombok.Getter;

public class CustomerRes {

    // 출고처 응답
    @Getter
    public static class CustomerDto {
        private Long id;
        private String code;
        private String name;
        private String address;
        private boolean active;

        public CustomerDto(Customer customer) {
            this.id = customer.getId();
            this.code = customer.getCode();
            this.name = customer.getName();
            this.address = customer.getAddress();
            this.active = customer.isActive();
        }
    }
}
