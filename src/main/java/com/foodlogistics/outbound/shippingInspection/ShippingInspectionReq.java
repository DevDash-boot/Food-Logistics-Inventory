package com.foodlogistics.outbound.shippingInspection;

import jakarta.validation.constraints.NotNull;

public class ShippingInspectionReq {

    // 출고 검수 요청
    public record CreateDto(@NotNull ShippingInspectionResult result, String reason) {
    }
}
