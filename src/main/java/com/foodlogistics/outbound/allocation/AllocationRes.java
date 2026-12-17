package com.foodlogistics.outbound.allocation;

import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;

import java.util.List;

public class AllocationRes {

    // 할당 1건
    public record AllocationDto(Long id, Long outboundLineId, Long inventoryBalanceId, Long inventoryLotId,
                                int quantity, AllocationStatus status) {
        public AllocationDto(Allocation allocation) {
            this(allocation.getId(), allocation.getOutboundLine().getId(), allocation.getInventoryBalanceId(),
                    allocation.getInventoryLotId(), allocation.getQuantity(), allocation.getAllocationStatus());
        }
    }

    // 할당 실행/해제 결과 (status는 출고 요청 상태)
    public record ResultDto(Long outboundOrderId, OutboundStatus status, List<AllocationDto> allocations) {
        public ResultDto(OutboundOrder order, List<Allocation> allocations) {
            this(order.getId(), order.getStatus(), allocations.stream().map(AllocationDto::new).toList());
        }
    }
}
