package com.foodlogistics.outbound.shipment;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.outbound.lotRecall.LotRecallRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.picking.PickingLine;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;

// 할당한 LOT가 지금도 출고 기준을 만족하는지 판정한다. 출고 확정과 할당 해제가 같은 기준을 쓴다.
@Component
@RequiredArgsConstructor
public class ShippabilityChecker {
    private final ShipmentStockPort shipmentStockPort;
    private final Clock outboundClock;
    private final LotRecallRepository lotRecallRepository;

    // 기준일은 오늘과 출고 요청일 중 늦은 날, 판정식은 FefoAllocator와 같다
    // 모든 LOT를 재고 ID 오름차순으로 잠그되(데드락 방지), 실제로 나가는(피킹 수량이 있는) LOT만 판정한다
    public boolean allShippable(Long organizationId, OutboundOrder outboundOrder, List<PickingLine> pickingLines) {
        LocalDate today = LocalDate.now(outboundClock);
        LocalDate requestedDate = outboundOrder.getRequestedDate().toLocalDate();
        LocalDate baseDate = today.isAfter(requestedDate) ? today : requestedDate;
        boolean shippable = true;
        List<PickingLine> sorted = pickingLines.stream()
                .sorted(Comparator.comparing(line -> line.getAllocation().getInventoryBalanceId()))
                .toList();
        for (PickingLine pickingLine : sorted) {
            ShipmentStockPort.LotInfo lot = shipmentStockPort.getLotForUpdate(
                    organizationId, pickingLine.getAllocation().getInventoryBalanceId());
            int requiredDays = Math.max(lot.minShippableDays(), 0);
            if (pickingLine.getQuantity() > 0
                    && ChronoUnit.DAYS.between(baseDate, lot.expirationDate()) < requiredDays) {
                shippable = false;
            }
        }
        List<Long> shippingLotIds = sorted.stream()
                .filter(pickingLine ->  pickingLine.getQuantity() > 0)
                .map(pickingLine -> pickingLine.getAllocation().getInventoryLotId())
                .distinct().toList();
        if (!shippingLotIds.isEmpty() && lotRecallRepository
                .existsActiveIn(organizationId, shippingLotIds)) {
            shippable = false;
        }
        return shippable;
    }
}
