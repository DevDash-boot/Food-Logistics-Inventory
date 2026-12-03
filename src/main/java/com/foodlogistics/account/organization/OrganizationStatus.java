package com.foodlogistics.account.organization;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum OrganizationStatus {
    ACTIVE("계정 활성화") ,
    INACTIVE("계정 비활성화");

    private final String msg;
}
