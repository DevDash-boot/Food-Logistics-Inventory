package com.foodlogistics.outbound.lotTrace;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.outbound.allocation.AllocationRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.picking.PickingLine;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
// LOT별 출고처 추적 서비스
public class LotTraceService {
    private final AllocationRepository allocationRepository;

    // LOT 번호 일부로 추적 후보 20건
    public List<LotTraceRes.LotDto> searchLots(Long organizationId, String keyword) {
        return allocationRepository.searchLots(organizationId, keyword.strip(), PageRequest.of(0, 20));
    }

    // LOT가 나간 출고처·수량·출고일 조회
    public LotTraceRes.TraceDto trace(Long organizationId, Long lotId) {
        InventoryLot lot = allocationRepository.findLot(lotId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        List<PickingLine> lines = allocationRepository.findShippedLines(lotId, organizationId);

        // 같은 출고 요청의 라인은 수량을 합산
        Map<Long, LotTraceRes.ShipmentDto> byOrder = new LinkedHashMap<>();
        for (PickingLine line : lines) {
            OutboundOrder order = line.getAllocation().getOutboundOrder();
            LotTraceRes.ShipmentDto shipment = new LotTraceRes.ShipmentDto(order.getId(),
                    order.getCustomer().getId(), order.getCustomer().getName(),
                    line.getQuantity(), order.getShippedAt());
            byOrder.merge(order.getId(), shipment, (existing, added) -> new LotTraceRes.ShipmentDto(
                    existing.outboundOrderId(), existing.customerId(), existing.customerName(),
                    existing.quantity() + added.quantity(), existing.shippedAt()));
        }

        return new LotTraceRes.TraceDto(lotId, lot.getLotNumber(), List.copyOf(byOrder.values()));
    }
}
