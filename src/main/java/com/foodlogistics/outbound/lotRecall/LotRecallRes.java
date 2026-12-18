package com.foodlogistics.outbound.lotRecall;

import com.foodlogistics.outbound.lotTrace.LotTraceRes;

import java.time.LocalDateTime;
import java.util.List;

public class LotRecallRes {

    // 리콜 1건 응답
    public record RecallDto(Long id, Long lotId, String reason, boolean active, LocalDateTime createdAt) {
        public RecallDto(LotRecall recall) {
            this(recall.getId(), recall.getInventoryLot().getId(), recall.getReason(),
                    recall.isActive(), recall.getCreatedAt());
        }
    }

    // 리콜 등록 응답 (이미 나간 출고처 포함)
    public record RegisterDto(RecallDto recall, List<LotTraceRes.ShipmentDto> shipments) { }
}
