package com.foodlogistics.outbound.shippingInspection;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class ShippingInspectionReq {

    // 출고 검수 요청
    @Schema(name = "ShippingInspectionCreateDto")
    public record CreateDto(@NotNull ShippingInspectionResult result,
                            @Size(max = 255, message = "검수 사유는 255자 이하입니다.") String reason,
                            Boolean hold) {
    }
}
