package com.foodlogistics.outbound.shipment;

import com.foodlogistics.outbound.outboundOrder.OutboundStatus;

import java.time.LocalDateTime;
import java.util.List;

public class ShipmentRes {
    // 출고 확정 응답
    public record ConfirmDto(Long id, OutboundStatus status, LocalDateTime shippedAt, List<LineDto> lines) { }

    // LOT별 실출고 수량
    public record LineDto(Long inventoryLotId, Long inventoryBalanceId, int quantity) { }
}
