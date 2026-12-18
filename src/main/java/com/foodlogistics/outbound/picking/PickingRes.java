package com.foodlogistics.outbound.picking;

import com.foodlogistics.outbound.outboundOrder.OutboundPriority;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

public class PickingRes {

    // 피킹 작업 응답 (assigneeId는 시작 전에는 null)
    public record PickingTaskDto(Long id, Long outboundOrderId, OutboundStatus outboundStatus,
                                 PickingStatus pickingStatus, Long assigneeId, List<PickingLineDto> lines,
                                 OutboundPriority priority) {
        // sortedLines: 서비스가 정렬한 라인. locationCodes: inventoryBalanceId → 위치 코드 (없는 라인은 null)
        public PickingTaskDto(PickingTask pickingTask, List<PickingLine> sortedLines,
                              Map<Long, String> locationCodes) {
            this(pickingTask.getId(), pickingTask.getOutboundOrder().getId(),
                    pickingTask.getOutboundOrder().getStatus(), pickingTask.getStatus(),
                    pickingTask.getAssignee() == null ? null : pickingTask.getAssignee().getId(),
                    toLineDtos(sortedLines, locationCodes), pickingTask.getOutboundOrder().getPriority());
        }

        // 받은 순서대로 pickSequence를 1부터 매긴다. (정렬은 서비스에서 한다)
        private static List<PickingLineDto> toLineDtos(List<PickingLine> lines, Map<Long, String> locationCodes) {
            return IntStream.range(0, lines.size())
                    .mapToObj(i -> new PickingLineDto(lines.get(i),
                            locationCodes.get(lines.get(i).getAllocation().getInventoryBalanceId()), i + 1))
                    .toList();
        }
    }

    // 작업자별 피킹 생산성: averageSeconds는 (완료-시작) 평균 초, shortRate는 0.0 ~ 1.0
    public record ProductivityDto(Long assigneeId, String assigneeName, long completedCount,
                                  long averageSeconds, double shortRate) {}

    // 생산성 일자별 추이: date는 완료일, 나머지 값의 의미는 ProductivityDto와 같다 (작업이 없는 날은 0)
    public record DailyProductivityDto(LocalDate date, long completedCount, long averageSeconds, double shortRate) {}

    // 부족 사유별 통계: lineCount는 그 사유로 부족 처리된 피킹 라인 수, shortQuantity는 부족 수량 합계(할당 - 실제 피킹)
    public record ShortReasonDto(String reason, long lineCount, long shortQuantity) {}

    // 피킹 라인 응답 (quantity는 피킹 전에는 null)
    public record PickingLineDto(Long id, Long allocationId, Long inventoryBalanceId, Long inventoryLotId,
                                 int allocatedQuantity, Integer quantity, String shortReason, String locationCode,
                                 int pickSequence) {
        // todo - 인벤토리 구현 후 inventoryBalanceId, inventoryLotId 수정
        public PickingLineDto(PickingLine pickingLine, String locationCode, int pickSequence) {
            this(pickingLine.getId(), pickingLine.getAllocation().getId(),
                    pickingLine.getAllocation().getInventoryBalanceId(), pickingLine.getAllocation().getInventoryLotId(),
                    pickingLine.getAllocation().getQuantity(), pickingLine.getQuantity(), pickingLine.getShortReason(),
                    locationCode, pickSequence);
        }
    }
}
