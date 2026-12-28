package com.foodlogistics.outbound.shipment;

import java.time.LocalDate;
import java.util.Collection;

public interface ShipmentStockPort {
    record LotInfo(LocalDate expirationDate, int minShippableDays) {
    }
    // 출고할 재고가 놓인 보관 위치를 ID 순서로 잠근다. 재고를 잠그기 전에 부른다.
    void lockLocations(Long organizationId, Collection<Long> inventoryBalanceIds);
    LotInfo getLotForUpdate(Long organizationId, Long inventoryBalanceId);
    void ship(Long organizationId, Long userId, Long outboundOrderId,
              Long inventoryBalanceId, int allocatedQuantity, int shippedQuantity);
}