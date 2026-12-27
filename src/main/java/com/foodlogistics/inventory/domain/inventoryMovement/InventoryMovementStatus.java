package com.foodlogistics.inventory.domain.inventoryMovement;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum InventoryMovementStatus {

    REQUESTED("이동 요청"),
    IN_PROGRESS("이동 진행 중"),
    COMPLETED("이동 완료"),
    CANCELLED("이동 취소");

    private final String description;
}