package com.foodlogistics.outbound.picking;

import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import lombok.Getter;

import java.util.List;

public class PickingRes {

    // 피킹 작업 응답
    @Getter
    public static class PickingTaskDto {
        private final Long id;
        private final Long outboundOrderId;
        private final OutboundStatus outboundStatus;
        private final PickingStatus pickingStatus;
        private final Long assigneeId;    // 시작 전에는 null
        private final List<PickingLineDto> lines;

        public PickingTaskDto(PickingTask pickingTask) {
            this.id = pickingTask.getId();
            this.outboundOrderId = pickingTask.getOutboundOrder().getId();
            this.outboundStatus = pickingTask.getOutboundOrder().getStatus();
            this.pickingStatus = pickingTask.getStatus();
            this.assigneeId = pickingTask.getAssignee() == null ? null : pickingTask.getAssignee().getId();
            this.lines = pickingTask.getLines().stream()
                    .map(PickingLineDto::new)
                    .toList();
        }
    }

    // 피킹 라인 응답
    @Getter
    public static class PickingLineDto {
        private final Long id;
        private final Long allocationId;
        private final Long inventoryBalanceId;    // todo - 인벤토리 구현 후 수정
        private final Long inventoryLotId;        // todo - 인벤토리 구현 후 수정
        private final int allocatedQuantity;
        private final Integer quantity;           // 피킹 전에는 null
        private final String shortReason;

        public PickingLineDto(PickingLine pickingLine) {
            this.id = pickingLine.getId();
            this.allocationId = pickingLine.getAllocation().getId();
            this.inventoryBalanceId = pickingLine.getAllocation().getInventoryBalanceId();
            this.inventoryLotId = pickingLine.getAllocation().getInventoryLotId();
            this.allocatedQuantity = pickingLine.getAllocation().getQuantity();
            this.quantity = pickingLine.getQuantity();
            this.shortReason = pickingLine.getShortReason();
        }
    }
}
