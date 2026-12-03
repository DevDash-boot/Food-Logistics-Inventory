package com.foodlogistics.account.user;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
public enum RoleCode {
    ORG_ADMIN("조직 관리자") ,
    INBOUND_STAFF("입고관리 직원") ,
    INVENTORY_STAFF("재고관리 직원") ,
    OUTBOUND_STAFF("출고관리 직원") ,
    QUALITY_STAFF("품질관리 직원");

    private final String msg;

    private RoleCode(String msg) {this.msg = msg;}
}
