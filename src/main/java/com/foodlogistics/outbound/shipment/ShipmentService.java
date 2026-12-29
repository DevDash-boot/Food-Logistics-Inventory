package com.foodlogistics.outbound.shipment;

import com.foodlogistics.common.audit.AuditLog;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.audit.AuditLogRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.outbound.allocation.Allocation;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import com.foodlogistics.outbound.picking.PickingLine;
import com.foodlogistics.outbound.picking.PickingRepository;
import com.foodlogistics.outbound.picking.PickingTask;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionRepository;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionResult;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ShipmentService {
    private final OutboundOrderRepository outboundOrderRepository;
    private final ShippingInspectionRepository shippingInspectionRepository;
    private final PickingRepository pickingRepository;
    private final ShipmentStockPort shipmentStockPort;
    private final ShippabilityChecker shippabilityChecker;
    private final Clock outboundClock;
    private final ApplicationEventPublisher eventPublisher;
    private final AuditLogRepository auditLogRepository;

    // 출고 확정
    @Transactional
    public ShipmentRes.ConfirmDto confirm(Long organizationId, Long userId, Long outboundOrderId) {
        // 1. 출고 요청을 조직 범위에서 잠그고 조회
        OutboundOrder outboundOrder = outboundOrderRepository.findForUpdate(outboundOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
        // 2. 검수 중인 요청만 확정할 수 있다(이미 확정한 요청도 여기서 막힌다)
        if (outboundOrder.getStatus() != OutboundStatus.INSPECTING) {
            throw new ApiException(ErrorCode.INVALID_STATE, "검수 중인 출고 요청만 확정할 수 있습니다.");
        }
        // 3. 최신 검수가 합격이어야 한다
        boolean passed = shippingInspectionRepository.findTopByOutboundOrderIdOrderByIdDesc(outboundOrderId)
                .map(latest -> latest.getResult() == ShippingInspectionResult.PASSED)
                .orElse(false);
        if (!passed) {
            throw new ApiException(ErrorCode.INVALID_STATE, "검수에 합격한 출고 요청만 확정할 수 있습니다.");
        }
        // 4. 피킹 라인을 할당과 같은 재고 잠금 순서로 가져온다 (데드락 방지)
        PickingTask pickingTask = pickingRepository.findByOutboundOrderId(outboundOrderId)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_STATE, "피킹 작업이 없는 출고 요청입니다."));
        List<PickingLine> pickingLines = pickingTask.getLines().stream()
                .sorted(Comparator.comparing(PickingLine::getAllocation, Allocation.STOCK_LOCK_ORDER))
                .toList();
        // 실출고 없는 확정 차단
        int shippedQuantity = pickingLines.stream().mapToInt(PickingLine::getQuantity).sum();
        if (shippedQuantity == 0) {
            throw new ApiException(ErrorCode.INVALID_STATE, "실제로 담은 상품이 없어 확정할 수 없습니다. 할당을 해제해 주세요.");
        }
        // 보관 위치 → 재고 순서: 재고를 잠그기 전에 실제로 나가는 라인의 위치부터 잠근다
        shipmentStockPort.lockLocations(organizationId, pickingLines.stream()
                .filter(pickingLine -> pickingLine.getQuantity() > 0)
                .map(pickingLine -> pickingLine.getAllocation().getInventoryBalanceId())
                .toList());
        // 5. 실제로 나가는 LOT가 모두 출고 기준을 통과한 뒤에 재고를 차감한다
        if (!shippabilityChecker.allShippable(organizationId, outboundOrder, pickingLines)) {
            throw new ApiException(ErrorCode.INVALID_STATE,
                    "출고 기준에 미달한 LOT가 있어 확정할 수 없습니다. 할당을 해제하고 다시 할당해 주세요.");
        }
        // 6. 라인마다 재고 차감을 요청하고 할당을 SHIPPED로 바꾼다
        for (PickingLine pickingLine : pickingLines) {
            Allocation allocation = pickingLine.getAllocation();
            shipmentStockPort.ship(organizationId, userId, outboundOrderId, allocation.getInventoryBalanceId(),
                    allocation.getQuantity(), pickingLine.getQuantity());
            allocation.markShipped();
        }
        // 7. 출고 요청 확정과 출고일 기록
        outboundOrder.ship(LocalDateTime.now(outboundClock));
        // 8. 감사 로그: 같은 트랜잭션이라 롤백되면 함께 사라진다
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "OUTBOUND_SHIPPED",
                "OutboundOrder",
                outboundOrder.getId(),
                "출고 확정 수량 " + shippedQuantity + ", 출고 요청 상태: " + outboundOrder.getStatus()
        ));
        // 9. 결과 반환: 라인 수량은 실출고(피킹) 수량
        List<ShipmentRes.LineDto> lines = pickingLines.stream()
                .map(pickingLine -> new ShipmentRes.LineDto(pickingLine.getAllocation().getInventoryLotId(),
                        pickingLine.getAllocation().getInventoryBalanceId(), pickingLine.getQuantity()))
                .toList();
        return new ShipmentRes.ConfirmDto(outboundOrder.getId(), outboundOrder.getStatus(),
                outboundOrder.getShippedAt(), lines);
    }

    // 출고 확정 결과 재조회
    public ShipmentRes.ShipmentDto getShipment(Long organizationId, Long outboundOrderId) {
        OutboundOrder outboundOrder = outboundOrderRepository.findDetail(outboundOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
        if (outboundOrder.getStatus() != OutboundStatus.SHIPPED) {
            throw new ApiException(ErrorCode.INVALID_STATE, "출고 확정한 요청만 조회할 수 있습니다.");
        }
        PickingTask pickingTask = pickingRepository.findByOutboundOrderId(outboundOrderId)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_STATE, "피킹 작업이 없는 출고 요청입니다."));
        AuditLog shippedLog = auditLogRepository.findByTargets(organizationId, "OutboundOrder",
                        outboundOrder.getId(), "OutboundOrder", outboundOrder.getId())
                .stream()
                .filter(log -> "OUTBOUND_SHIPPED".equals(log.getAction()))
                .findFirst()
                .orElse(null);
        Long confirmedById = shippedLog == null ? null : shippedLog.getUser().getId();
        String confirmedByName = shippedLog == null ? null : shippedLog.getUser().getName();
        List<ShipmentRes.ShipmentLineDto> lines = pickingTask.getLines().stream()
                .sorted(Comparator.comparing(line -> line.getAllocation().getInventoryBalanceId()))
                .map(line -> {
                    Allocation allocation = line.getAllocation();
                    return new ShipmentRes.ShipmentLineDto(allocation.getInventoryLotId(),
                            allocation.getInventoryBalanceId(),
                            allocation.getInventoryLot().getLotNumber(),
                            allocation.getInventoryBalance().getStorageLocation().getCode(),
                            allocation.getQuantity(), line.getQuantity());
                })
                .toList();
        // 컬럼 추가 전 버전의 서버가 확정한 요청은 확정 당시 값이 없어 현재 출고처로 표시
        boolean recorded = outboundOrder.getShippedCustomerName() != null;
        return new ShipmentRes.ShipmentDto(outboundOrder.getId(), outboundOrder.getStatus(),
                outboundOrder.getShippedAt(), confirmedById, confirmedByName,
                recorded ? outboundOrder.getShippedCustomerName() : outboundOrder.getCustomer().getName(),
                recorded ? outboundOrder.getShippedCustomerAddress() : outboundOrder.getCustomer().getAddress(),
                lines);
    }
}
