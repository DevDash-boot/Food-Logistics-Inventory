package com.foodlogistics.outbound.allocation;

import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import lombok.Getter;

import java.util.List;

public class AllocationRes {

    // 할당 1건
    @Getter
    public static class AllocationDto {
        private final Long id;
        private final Long outboundLineId;
        private final Long inventoryBalanceId;
        private final Long inventoryLotId;
        private final int quantity;
        private final AllocationStatus status;

        public AllocationDto(Allocation allocation) {
            this.id = allocation.getId();
            this.outboundLineId = allocation.getOutboundLine().getId();
            this.inventoryBalanceId = allocation.getInventoryBalanceId();
            this.inventoryLotId = allocation.getInventoryLotId();
            this.quantity = allocation.getQuantity();
            this.status = allocation.getAllocationStatus();
        }
    }

    // 할당 실행/해제 결과
    @Getter
    public static class ResultDto {
        private final Long outboundOrderId;
        private final OutboundStatus status;    // 출고 요청 상태
        private final List<AllocationDto> allocations;

        public ResultDto(OutboundOrder order, List<Allocation> allocations) {
            this.outboundOrderId = order.getId();
            this.status = order.getStatus();
            this.allocations = allocations.stream()
                    .map(AllocationDto::new)
                    .toList();
        }
    }
}
