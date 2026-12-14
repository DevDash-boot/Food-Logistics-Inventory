package com.foodlogistics.outbound.shipment;

import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.List;

public class ShipmentRes {
    @Getter
    public static class ConfirmDto {
        private final Long id;
        private final OutboundStatus status;
        private final LocalDateTime shippedAt;
        private final List<LineDto> lines;

        public ConfirmDto(Long id, OutboundStatus status, LocalDateTime shippedAt, List<LineDto> lines) {
            this.id = id;
            this.status = status;
            this.shippedAt = shippedAt;
            this.lines = lines;
        }
    }

    @Getter
    public static class LineDto {
        private final Long inventoryLotId;
        private final Long inventoryBalanceId;
        private final int quantity;

        public LineDto(Long inventoryLotId, Long inventoryBalanceId, int quantity) {
            this.inventoryLotId = inventoryLotId;
            this.inventoryBalanceId = inventoryBalanceId;
            this.quantity = quantity;
        }
    }
}