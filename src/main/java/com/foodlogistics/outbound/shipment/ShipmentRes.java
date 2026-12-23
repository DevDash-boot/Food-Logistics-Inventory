package com.foodlogistics.outbound.shipment;

import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.List;

public class ShipmentRes {
    // 출고 확정 응답
    public record ConfirmDto(Long id, OutboundStatus status, LocalDateTime shippedAt, List<LineDto> lines) { }

    // LOT별 실출고 수량
    @Schema(name = "ShipmentLineResDto")
    public record LineDto(Long inventoryLotId, Long inventoryBalanceId, int quantity) { }
}
