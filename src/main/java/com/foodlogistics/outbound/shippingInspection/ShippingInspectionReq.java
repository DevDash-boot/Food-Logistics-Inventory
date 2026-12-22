package com.foodlogistics.outbound.shippingInspection;

import jakarta.validation.constraints.NotNull;

public class ShippingInspectionReq {

    // 출고 검수 요청, 보류 선택은 불합격일 때만
    public record CreateDto(@NotNull ShippingInspectionResult result, String reason, Boolean hold) {
    }
}
