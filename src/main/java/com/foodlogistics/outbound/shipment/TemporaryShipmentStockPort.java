package com.foodlogistics.outbound.shipment;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;

// todo [임시 구현] B의 재고 API가 공개되면 실제 어댑터로 교체하고 삭제한다.
@Component
@RequiredArgsConstructor
public class TemporaryShipmentStockPort implements ShipmentStockPort {
    private final Clock outboundClock;

    @Override
    public LotInfo getLotForUpdate(Long organizationId, Long inventoryBalanceId) {
        // 할당용 임시 구현(TemporaryAllocationStockPort)의 LOT와 값을 맞춘다
        long daysLeft = inventoryBalanceId == 2L ? 60 : 30;
        return new LotInfo(LocalDate.now(outboundClock).plusDays(daysLeft), 1);
    }

    @Override
    public void ship(Long organizationId, Long userId, Long outboundOrderId,
                     Long inventoryBalanceId, int allocatedQuantity, int shippedQuantity){}
}