package com.foodlogistics.outbound.shipment;

import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.List;

public class ShipmentRes {
    // 출고 확정 응답
    public record ConfirmDto(Long id, OutboundStatus status, LocalDateTime shippedAt, List<LineDto> lines) { }

    // 출고 확정 결과 재조회 응답
    @Schema(name = "ShipmentDetailDto")
    public record ShipmentDto(Long id, OutboundStatus status, LocalDateTime shippedAt,
                              Long confirmedById, String confirmedByName,
                              String customerName, String customerAddress, List<ShipmentLineDto> lines) {
    }

    // 재조회 LOT별 출고 수량
    @Schema(name = "ShipmentLineDto")
    public record ShipmentLineDto(Long inventoryLotId, Long inventoryBalanceId, String lotNumber,
                                    String locationCode, int allocatedQuantity, int quantity){
    }

    // LOT별 실출고 수량
    @Schema(name = "ShipmentLineResDto")
    public record LineDto(Long inventoryLotId, Long inventoryBalanceId, int quantity) { }
}
