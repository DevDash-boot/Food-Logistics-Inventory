package com.foodlogistics.outbound.shipment;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// 테스트 전용 가짜 재고. ship 호출을 기록하고 LOT 유통기한·기준일수와 실패를 조절한다. (@Component 금지)
// 한계: 실제 수량 차감과 거래 이력은 확인하지 못한다. ShipmentRealStockTest가 실제 재고로 확인한다.
public class FakeShipmentStockPort implements ShipmentStockPort {

    public record ShipCall(Long outboundOrderId, Long inventoryBalanceId, int allocatedQuantity, int shippedQuantity) { }

    private final List<ShipCall> shipCalls = new ArrayList<>();
    private final Map<Long, LotInfo> lots = new HashMap<>();
    private int attempts;
    private int failAtCall = -1;

    public synchronized void reset() {
        shipCalls.clear();
        lots.clear();
        attempts = 0;
        failAtCall = -1;
    }

    public synchronized void lot(long balanceId, LocalDate expirationDate, int minShippableDays) {
        lots.put(balanceId, new LotInfo(expirationDate, minShippableDays));
    }

    // n번째 ship 호출에서 예외를 던진다.
    public synchronized void failOnShipCall(int n) {
        failAtCall = n;
    }

    public synchronized List<ShipCall> shipCalls() {
        return List.copyOf(shipCalls);
    }

    // 가짜 재고에는 보관 위치가 없어 잠글 것이 없다.
    @Override
    public void lockLocations(Long organizationId, Collection<Long> inventoryBalanceIds) {
    }

    @Override
    public synchronized LotInfo getLotForUpdate(Long organizationId, Long inventoryBalanceId) {
        // 따로 지정하지 않은 LOT는 출고 기준을 넉넉히 넘는다
        return lots.getOrDefault(inventoryBalanceId, new LotInfo(LocalDate.now().plusYears(1), 1));
    }

    @Override
    public synchronized void ship(Long organizationId, Long userId, Long outboundOrderId,
                                  Long inventoryBalanceId, int allocatedQuantity, int shippedQuantity) {
        if (++attempts == failAtCall) {
            throw new IllegalStateException("재고 차감 중 오류 (테스트용 실패 주입)");
        }
        shipCalls.add(new ShipCall(outboundOrderId, inventoryBalanceId, allocatedQuantity, shippedQuantity));
    }
}
