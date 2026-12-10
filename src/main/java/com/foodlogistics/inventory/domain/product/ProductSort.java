package com.foodlogistics.inventory.domain.product;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum ProductSort {
    ID("최근순"),
    SKU("SKU순"),
    NAME("상품명순");

    private final String msg;
}
