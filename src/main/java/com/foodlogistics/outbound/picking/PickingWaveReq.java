package com.foodlogistics.outbound.picking;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public class PickingWaveReq {

    // 묶기 요청
    @Schema(name = "PickingWaveCreateDto")
    public record CreateDto(
            @NotNull(message = "피킹 작업은 필수입니다.")
            @Size(min = 2, message = "피킹 작업은 2건 이상 선택해야 합니다.")
            List<@NotNull(message = "피킹 작업 ID는 비울 수 없습니다.") Long> taskIds) {}

    // 묶음 완료 요청
    @Schema(name = "PickingWaveCompleteDto")
    public record CompleteDto(
            @NotEmpty(message = "피킹 라인은 1개 이상 입력해야 합니다.")
            List<PickingReq.@Valid @NotNull LineDto> lines) {}
}
