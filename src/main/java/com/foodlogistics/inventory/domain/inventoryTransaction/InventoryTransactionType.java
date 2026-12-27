package com.foodlogistics.inventory.domain.inventoryTransaction;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum InventoryTransactionType {

    RECEIPT("입고"),
    PUTAWAY("적치"),
    ALLOCATION("할당"),
    RELEASE("할당 해제"),
    SHIPMENT("출고"),
    RETURN("반품"),
    QUARANTINE("격리"),
    SUPPLIER_RETURN("거래처 반송"),
    ADJUSTMENT("재고 조정"),
    DISPOSAL("폐기"),
    MOVE_OUT("이동 출발"),
    MOVE_IN("이동 도착");

    private final String description;
}