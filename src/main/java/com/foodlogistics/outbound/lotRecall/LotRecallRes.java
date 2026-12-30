package com.foodlogistics.outbound.lotRecall;

import com.foodlogistics.outbound.lotTrace.LotTraceRes;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;

import java.time.LocalDateTime;
import java.util.List;

public class LotRecallRes {

    // 리콜 1건 응답
    public record RecallDto(Long id, Long lotId, String lotNumber, String reason, boolean active, LocalDateTime createdAt) {
        public RecallDto(LotRecall recall) {
            this(recall.getId(), recall.getInventoryLot().getId(), recall.getInventoryLot().getLotNumber(), recall.getReason(),
                    recall.isActive(), recall.getCreatedAt());
        }
    }

    // 리콜 LOT를 잡고 있는 진행 중 출고
    public record PendingOrderDto(Long outboundOrderId, String customerName, OutboundStatus status,
                                  LocalDateTime requestedDate, int quantity) { }

    // 리콜 등록 응답 (이미 나간 출고처 포함)
    public record RegisterDto(RecallDto recall, List<LotTraceRes.ShipmentDto> shipments,
                              List<PendingOrderDto> pendingOrders) { }
}
