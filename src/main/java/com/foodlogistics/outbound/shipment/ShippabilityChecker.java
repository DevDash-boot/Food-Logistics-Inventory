package com.foodlogistics.outbound.shipment;

import com.foodlogistics.outbound.allocation.Allocation;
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

@Component
@RequiredArgsConstructor
public class ShippabilityChecker {
    private final ShipmentStockPort shipmentStockPort;
    private final Clock outboundClock;
    private final LotRecallRepository lotRecallRepository;

    // 기준일은 오늘과 출고 요청일 중 늦은 날
    public boolean allShippable(Long organizationId, OutboundOrder outboundOrder, List<PickingLine> pickingLines) {
        LocalDate today = LocalDate.now(outboundClock);
        LocalDate requestedDate = outboundOrder.getRequestedDate().toLocalDate();
        LocalDate baseDate = today.isAfter(requestedDate) ? today : requestedDate;
        boolean shippable = true;
        List<PickingLine> sorted = pickingLines.stream()
                .sorted(Comparator.comparing(PickingLine::getAllocation, Allocation.STOCK_LOCK_ORDER))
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
        if (shippingLotIds.isEmpty()) {
            return shippable;
        }
        // 진행 중인 리콜 등록을 기다린 뒤 확인
        lotRecallRepository.lockLots(shippingLotIds);
        return shippable && lotRecallRepository.findActiveForShare(organizationId, shippingLotIds).isEmpty();
    }
}
