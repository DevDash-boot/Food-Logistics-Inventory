package com.foodlogistics.inventory.domain.supplier;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum SupplierSort {
    ID("최근순"),
    CODE("코드순"),
    NAME("이름순");

    private final String msg;
}
