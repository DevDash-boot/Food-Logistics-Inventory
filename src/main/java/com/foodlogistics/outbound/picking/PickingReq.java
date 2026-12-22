package com.foodlogistics.outbound.picking;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public class PickingReq {

    // 피킹 완료 요청
    public record CompleteDto(@NotEmpty List<@NotNull @Valid LineDto> lines) {
    }

    // 담당자 변경 요청
    public record ReassignDto(@NotNull(message = "담당자는 필수입니다.") Long assigneeId) {
    }

    // 라인별 실제 피킹 수량
    public record LineDto(@NotNull Long pickingLineId, @NotNull Integer quantity,
                          @Size(max = 255, message = "부족 사유는 255자 이하입니다.") String shortReason) {
    }
}
