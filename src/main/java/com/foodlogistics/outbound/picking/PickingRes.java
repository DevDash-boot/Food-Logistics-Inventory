package com.foodlogistics.outbound.picking;

import com.foodlogistics.outbound.outboundOrder.OutboundStatus;

import java.util.List;

public class PickingRes {

    // 피킹 작업 응답 (assigneeId는 시작 전에는 null)
    public record PickingTaskDto(Long id, Long outboundOrderId, OutboundStatus outboundStatus,
                                 PickingStatus pickingStatus, Long assigneeId, List<PickingLineDto> lines) {
        public PickingTaskDto(PickingTask pickingTask) {
            this(pickingTask.getId(), pickingTask.getOutboundOrder().getId(),
                    pickingTask.getOutboundOrder().getStatus(), pickingTask.getStatus(),
                    pickingTask.getAssignee() == null ? null : pickingTask.getAssignee().getId(),
                    pickingTask.getLines().stream().map(PickingLineDto::new).toList());
        }
    }

    // 피킹 라인 응답 (quantity는 피킹 전에는 null)
    public record PickingLineDto(Long id, Long allocationId, Long inventoryBalanceId, Long inventoryLotId,
                                 int allocatedQuantity, Integer quantity, String shortReason) {
        // todo - 인벤토리 구현 후 inventoryBalanceId, inventoryLotId 수정
        public PickingLineDto(PickingLine pickingLine) {
            this(pickingLine.getId(), pickingLine.getAllocation().getId(),
                    pickingLine.getAllocation().getInventoryBalanceId(), pickingLine.getAllocation().getInventoryLotId(),
                    pickingLine.getAllocation().getQuantity(), pickingLine.getQuantity(), pickingLine.getShortReason());
        }
    }
}
