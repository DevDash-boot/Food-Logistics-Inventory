package com.foodlogistics.inventory.domain.supplier;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum SupplierStatus {
    ACTIVE("거래 활성화"),
    INACTIVE("거래 비활성화");

    private final String msg;
}
