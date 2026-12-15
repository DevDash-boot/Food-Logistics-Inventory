package com.foodlogistics.outbound.shipment;

import java.time.LocalDate;

public interface ShipmentStockPort {
    record LotInfo(LocalDate expirationDate, int minShippableDays) {
    }
    LotInfo getLotForUpdate(Long organizationId, Long inventoryBalanceId);
    void ship(Long organizationId, Long userId, Long outboundOrderId,
              Long inventoryBalanceId, int allocatedQuantity, int shippedQuantity);
}