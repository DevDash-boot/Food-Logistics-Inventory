package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.common.audit.AuditLog;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionResult;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public class OutboundOrderRes {
    // 출고 요청 응답
    public record OrderDto(Long id, OutboundStatus status, LocalDateTime requestedDate,
                           Long customerId, String customerName, List<LineDto> lines, OutboundPriority priority,
                           OutboundCancelReason cancelReason, String cancelMemo, boolean sameDayTarget,
                           ShippingInspectionResult inspectionResult) {
        public OrderDto(OutboundOrder order) {
            this(order, order.getLines().stream().map(LineDto::new).toList(), null);
        }

        // 상품별 가용 수량과 최신 검수 결과를 채운 응답
        public OrderDto(OutboundOrder order, Map<Long, Integer> available,
                        ShippingInspectionResult inspectionResult) {
            this(order, order.getLines().stream()
                    .map(line -> new LineDto(line, available.getOrDefault(line.getProductId(), 0)))
                    .toList(), inspectionResult);
        }

        private OrderDto(OutboundOrder order, List<LineDto> lines, ShippingInspectionResult inspectionResult) {
            this(order.getId(), order.getStatus(), order.getRequestedDate(),
                    order.getCustomer().getId(), order.getCustomer().getName(), lines, order.getPriority(),
                    order.getCancelReason(), order.getCancelMemo(), order.isSameDayTarget(), inspectionResult);
        }
    }

    // 출고 요청 재고 확인 응답 (조회 전용)
    public record StockCheckDto(Long id, boolean allAvailable, List<StockCheckLineDto> lines) {
        public StockCheckDto(OutboundOrder order, Map<Long, Integer> available) {
            this(order.getId(), order.getLines().stream()
                    .map(line -> StockCheckLineDto.of(line, available))
                    .toList());
        }

        private StockCheckDto(Long id, List<StockCheckLineDto> lines) {
            this(id, lines.stream().allMatch(line -> line.shortage() == 0), lines);
        }
    }

    // 기간별 출고 실적 응답
    public record PerformanceDto(LocalDate date, Long customerId, String customerName,
                                 Long orderCount, Long quantity) {
    }

    // 진행 이력 한 건
    public record HistoryDto(Long id, String action, Long actorId, String actorName, String summary,
                             LocalDateTime createdAt) {
        public HistoryDto(AuditLog log) {
            this(log.getId(), log.getAction(), log.getUser().getId(), log.getUser().getName(),
                    log.getChangeSummary(), log.getCreatedAt());
        }
    }

    // 출고 현황 요약 응답
    public record SummaryDto(Map<OutboundStatus, Long> statusCounts, long todayScheduled,
                             long urgentPending, long todayPickingCompleted, long overdue) {
    }

    // 재고 확인 상품별 결과
    public record StockCheckLineDto(Long lineId, Long productId, Integer requestedQuantity,
                                    Integer availableQuantity, Integer shortage) {
        private static StockCheckLineDto of(OutboundLine line, Map<Long, Integer> available) {
            int requested = line.getRequestedQuantity();
            int availableQty = available.getOrDefault(line.getProductId(), 0);
            return new StockCheckLineDto(line.getId(), line.getProductId(), requested, availableQty,
                    Math.max(0, requested - availableQty));
        }
    }

    // 출고 요청 상품 (가용 수량은 상세 조회에서만 채운다)
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(name = "OutboundOrderLineResDto")
    public record LineDto(Long id, Long productId, String productName, Integer requestedQuantity, Integer availableQuantity) {
        public LineDto(OutboundLine line) {
            this(line, null);
        }

        public LineDto(OutboundLine line, Integer availableQuantity) {
            this(line.getId(), line.getProductId(), line.getProduct().getName(), line.getRequestedQuantity(),
                    availableQuantity);
        }
    }
}
