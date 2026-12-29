package com.foodlogistics.outbound.picking;

import com.foodlogistics.outbound.allocation.AllocationStockPort.StockLocation;
import com.foodlogistics.outbound.outboundOrder.OutboundPriority;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

public class PickingRes {

    // 피킹 작업 응답
    public record PickingTaskDto(Long id, Long outboundOrderId, OutboundStatus outboundStatus,
                                 PickingStatus pickingStatus, Long assigneeId, List<PickingLineDto> lines,
                                 OutboundPriority priority, Long waveId, LocalDateTime requestedDate) {
        public PickingTaskDto(PickingTask pickingTask, List<PickingLine> sortedLines,
                              Map<Long, StockLocation> locations, Map<Long, String> lotNumbers,
                              Map<Long, LocalDate> expirations) {
            this(pickingTask.getId(), pickingTask.getOutboundOrder().getId(),
                    pickingTask.getOutboundOrder().getStatus(), pickingTask.getStatus(),
                    pickingTask.getAssignee() == null ? null : pickingTask.getAssignee().getId(),
                    toLineDtos(sortedLines, locations, lotNumbers, expirations), pickingTask.getOutboundOrder().getPriority(),
                    pickingTask.getWave() == null ? null : pickingTask.getWave().getId(),
                    pickingTask.getOutboundOrder().getRequestedDate());
        }
        private static List<PickingLineDto> toLineDtos(List<PickingLine> lines, Map<Long, StockLocation> locations,
                                                       Map<Long, String> lotNumbers,
                                                       Map<Long, LocalDate> expirations) {
            return IntStream.range(0, lines.size())
                    .mapToObj(i -> new PickingLineDto(lines.get(i),
                            locations.get(lines.get(i).getAllocation().getInventoryBalanceId()),
                            lotNumbers.get(lines.get(i).getAllocation().getInventoryLotId()),
                            expirations.get(lines.get(i).getAllocation().getInventoryLotId()), i + 1))
                    .toList();
        }
    }

    // 작업자별 피킹 생산성
    public record ProductivityDto(Long assigneeId, String assigneeName, long completedCount,
                                  long averageSeconds, double shortRate) {}

    // 생산성 일자별 추이
    public record DailyProductivityDto(LocalDate date, long completedCount, long averageSeconds, double shortRate) {}

    // 오래 방치된 진행 중 작업
    public record StalledTaskDto(Long taskId, Long outboundOrderId, Long assigneeId,
                                 String assigneeName, LocalDateTime startedAt, long elapsedMinutes) {}

    // 평균보다 오래 걸려 완료한 작업
    public record SlowTaskDto(Long taskId, Long outboundOrderId, Long assigneeId, String assigneeName,
                              LocalDateTime completedAt, long durationSeconds, long averageSeconds) {}

    // 부족 사유별 통계
    public record ShortReasonDto(String reason, long lineCount, long shortQuantity) {}

    // 덜 담은 뒤 아직 실사하지 않은 재고
    public record ShortStockDto(Long inventoryBalanceId, String productName, String lotNumber, String warehouseName,
                                String locationCode, int availableQuantity, long shortQuantity, List<String> reasons,
                                LocalDateTime lastPickedAt) {}

    // 담당자 선택
    public record AssigneeDto(Long id, String name){}

    // 피킹 라인 응답
    public record PickingLineDto(Long id, Long allocationId, Long inventoryBalanceId, Long inventoryLotId,
                                 int allocatedQuantity, Integer quantity, String shortReason, String warehouseName,
                                 String locationCode, String productName, String lotNumber,
                                 LocalDate expirationDate, int pickSequence) {
        public PickingLineDto(PickingLine pickingLine, StockLocation location, String lotNumber,
                              LocalDate expirationDate, int pickSequence) {
            this(pickingLine.getId(), pickingLine.getAllocation().getId(),
                    pickingLine.getAllocation().getInventoryBalanceId(), pickingLine.getAllocation().getInventoryLotId(),
                    pickingLine.getAllocation().getQuantity(), pickingLine.getQuantity(), pickingLine.getShortReason(),
                    location == null ? null : location.warehouseName(),
                    location == null ? null : location.locationCode(),
                    pickingLine.getAllocation().getOutboundLine().getProductName(),
                    lotNumber, expirationDate, pickSequence);
        }
    }
}
