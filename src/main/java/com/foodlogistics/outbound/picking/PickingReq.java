package com.foodlogistics.outbound.picking;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public class PickingReq {

    // 피킹 완료 요청 (수량 범위와 부족 사유 검사는 PickingLine.pick)
    public record CompleteDto(@NotEmpty List<@NotNull @Valid LineDto> lines) {
    }

    // 라인별 실제 피킹 수량
    public record LineDto(@NotNull Long pickingLineId, @NotNull Integer quantity, String shortReason) {
    }
}
