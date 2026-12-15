package com.foodlogistics.inventory.domain.StorageLocation;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum StorageType {
    AMBIENT("상온보관"),
    CHILLED("냉장보관"),
    FROZEN("냉동보관");

    private final String msg;
}
