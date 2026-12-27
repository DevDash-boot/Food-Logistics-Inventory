package com.foodlogistics.inventory.domain.inventoryAdjustment;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum AdjustmentReasonType {
    DAMAGE("파손"),
    LOSS("분실"),
    COUNT_ERROR("수량 착오"),
    RECEIVING_ERROR("입고 오류"),
    SHIPPING_ERROR("출고 오류"),
    OTHER("기타");

    private final String description;
}
