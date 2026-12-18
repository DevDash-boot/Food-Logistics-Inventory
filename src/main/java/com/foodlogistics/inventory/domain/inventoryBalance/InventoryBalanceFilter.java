package com.foodlogistics.inventory.domain.inventoryBalance;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum InventoryBalanceFilter {

    QUARANTINED("격리"),
    EXPIRED("만료");

    private final String description;
}
