package com.foodlogistics.outbound.picking;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.util.List;

public class PickingWaveRes {

    // 묶음 응답
    @Schema(name = "PickingWaveDto")
    public record WaveDto(Long id, PickingStatus status, Long assigneeId,
                          List<PickingRes.PickingTaskDto> tasks, List<WalkLineDto> walkLines) {
        public WaveDto(PickingWave wave, List<PickingRes.PickingTaskDto> tasks, List<WalkLineDto> walkLines) {
            this(wave.getId(), wave.getStatus(),
                    wave.getAssignee() == null ? null : wave.getAssignee().getId(), tasks, walkLines);
        }
    }

    // 위치·LOT별로 합친 걷기 순서
    @Schema(name = "PickingWaveWalkLineDto")
    public record WalkLineDto(String locationCode, String lotNumber, LocalDate expirationDate,
                              int totalQuantity, int pickSequence, List<WalkItemDto> items) {}

    // 합친 줄에 포함된 작업별 라인
    @Schema(name = "PickingWaveWalkItemDto")
    public record WalkItemDto(Long taskId, Long outboundOrderId, Long pickingLineId,
                              int allocatedQuantity, Integer quantity, String shortReason) {}
}
