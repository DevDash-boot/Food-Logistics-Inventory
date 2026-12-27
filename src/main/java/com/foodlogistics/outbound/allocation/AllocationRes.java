package com.foodlogistics.outbound.allocation;

import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public class AllocationRes {

    // 할당 1건
    public record AllocationDto(Long id, Long outboundLineId, Long inventoryBalanceId, Long inventoryLotId,
                                int quantity, AllocationStatus status, LocalDate expirationDate,
                                Integer fefoRank, Long remainingDays, String lotNumber) {
        // 할당 근거가 없는 응답
        public AllocationDto(Allocation allocation) {
            this(allocation.getId(), allocation.getOutboundLine().getId(), allocation.getInventoryBalanceId(),
                    allocation.getInventoryLotId(), allocation.getQuantity(), allocation.getAllocationStatus(),
                    null, null, null, null);
        }
        // 유통기한·순번·잔여 일수·LOT 번호를 담은 응답
        public AllocationDto(Allocation allocation, LocalDate expirationDate, int fefoRank, long remainingDays,
                             String lotNumber) {
            this(allocation.getId(), allocation.getOutboundLine().getId(), allocation.getInventoryBalanceId(),
                    allocation.getInventoryLotId(), allocation.getQuantity(), allocation.getAllocationStatus(),
                    expirationDate, fefoRank, remainingDays, lotNumber);
        }
    }

    // 할당 실행/해제 결과
    public record ResultDto(Long outboundOrderId, OutboundStatus status, List<AllocationDto> allocations) {
        public ResultDto(OutboundOrder order, List<Allocation> allocations) {
            this(order.getId(), order.getStatus(), allocations.stream().map(AllocationDto::new).toList());
        }
    }

    // 할당 미리 보기 결과
    public record PreviewDto(Long outboundOrderId, OutboundStatus status, boolean fullyAllocatable,
                             LocalDateTime calculatedAt, List<PreviewLineDto> lines) {
    }

    // 미리 보기 상품별 결과
    public record PreviewLineDto(Long outboundLineId, Long productId, int requestedQuantity,
                                 int allocatableQuantity, int shortage, List<PreviewPickDto> picks) {
    }

    // 미리 보기 LOT별 할당 수량
    public record PreviewPickDto(Long inventoryBalanceId, Long inventoryLotId, LocalDate expirationDate,
                                 int fefoRank, long remainingDays, int quantity) {
    }

    // 재고 일부만 잡은 채 오래 기다리는 출고 요청
    public record PartialAllocationDto(Long outboundOrderId, String customerName, LocalDateTime requestedDate,
                                       long allocatedQuantity, LocalDateTime allocatedAt, long elapsedMinutes) {
    }

    // 일괄 할당 결과
    public record BatchDto(int requested, int allocated, int waiting, int skipped, int failed, List<BatchItemDto> items) {
    }

    // 일괄 할당 요청별 결과
    public record BatchItemDto(Long outboundOrderId, BatchOutcome outcome, int allocatedQuantity, String message) {
    }

    // ALLOCATED : 전부 할당.
    // WAITING_STOCK : 일부만 할당돼 대기.
    // SKIPPED : 이미 할당됐거나 할당할 수 없는 상태라 건너뜀.
    // FAILED : 예외로 실패
    public enum BatchOutcome {
        ALLOCATED, WAITING_STOCK, SKIPPED, FAILED
    }
}
