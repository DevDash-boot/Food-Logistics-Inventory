package com.foodlogistics.outbound.shippingInspection;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

public class ShippingInspectionReq {

    // 출고 검수 요청
    @Schema(name = "ShippingInspectionCreateDto")
    public record CreateDto(@NotNull ShippingInspectionResult result, String reason, Boolean hold) {
    }
}
