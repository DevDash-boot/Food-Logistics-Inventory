package com.foodlogistics.inventory.domain;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum InventoryStatus {
    ACTIVE("거래 활성화"),
    INACTIVE("거래 비활성화"),
    DELETED("삭제됨");

    private final String msg;
}
