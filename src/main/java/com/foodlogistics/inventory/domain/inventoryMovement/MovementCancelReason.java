package com.foodlogistics.inventory.domain.inventoryMovement;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum MovementCancelReason {

    MANUAL_CANCEL("사용자 취소"),
    INSUFFICIENT_STOCK("출발지 가용재고 부족"),
    INSUFFICIENT_CAPACITY("도착지 보관 용량 부족");

    private final String description;
}