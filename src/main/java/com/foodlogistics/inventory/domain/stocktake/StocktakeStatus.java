package com.foodlogistics.inventory.domain.stocktake;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum StocktakeStatus {

    IN_PROGRESS("실사 진행 중"),
    COMPLETED("실사 완료"),
    ADJUSTED("조정 완료"),
    CANCELLED("실사 취소"),
    CLOSED("실사 마감");

    private final String description;
}
