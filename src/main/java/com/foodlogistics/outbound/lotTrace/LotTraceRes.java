package com.foodlogistics.outbound.lotTrace;

import java.time.LocalDateTime;
import java.util.List;

public class LotTraceRes {
    // LOT 정보와 출고 내역 목록
    public record TraceDto(Long lotId, String lotNumber, List<ShipmentDto> shipments) { }

    // 추적 후보 LOT와 나간 출고 요청 수
    public record LotDto(Long lotId, String lotNumber, String productName, long shippedCount) { }

    // 출고 요청 1건의 출고처·수량·출고일
    public record ShipmentDto(Long outboundOrderId, Long customerId, String customerName,
                              int quantity, LocalDateTime shippedAt) { }
}
