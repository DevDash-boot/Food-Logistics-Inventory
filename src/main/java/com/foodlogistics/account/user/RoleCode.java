package com.foodlogistics.account.user;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum RoleCode {
    ORG_ADMIN("조직 관리자") ,
    INBOUND_STAFF("입고 직원") ,
    INVENTORY_STAFF("재고 직원") ,
    OUTBOUND_STAFF("출고 직원") ,
    QUALITY_STAFF("품질 관리 직원");

    private final String msg;
}
