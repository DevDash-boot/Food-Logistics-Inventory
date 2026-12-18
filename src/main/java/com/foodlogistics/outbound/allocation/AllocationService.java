package com.foodlogistics.outbound.allocation;

import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.outbound.lotRecall.LotRecallRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundLine;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import com.foodlogistics.outbound.picking.PickingService;
import com.foodlogistics.outbound.shipment.ShippabilityChecker;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AllocationService {
    private final AllocationRepository allocationRepository;
    private final OutboundOrderRepository outboundOrderRepository;
    private final AllocationStockPort allocationStockPort;
    private final FefoAllocator fefoAllocator = new FefoAllocator();
    private final PickingService pickingService;
    private final ShippingInspectionService shippingInspectionService;
    private final ShippabilityChecker shippabilityChecker;
    private final ApplicationEventPublisher eventPublisher;
    private final LotRecallRepository lotRecallRepository;

    // 할당 실행: 유통기한이 빠른 LOT부터 할당한다. (FEFO)
    @Transactional
    public AllocationRes.ResultDto allocate(Long organizationId, Long userId, Long outboundOrderId) {
        // 1. 출고 요청을 조직 범위에서 잠그고 조회
        OutboundOrder outboundOrder = outboundOrderRepository.findForUpdate(outboundOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
        // 2. 이미 ALLOCATED 할당이 있으면 기존 결과 반환 (멱등성)
        List<Allocation> existing = allocationRepository.findByOutboundOrderIdAndAllocationStatus(outboundOrderId, AllocationStatus.ALLOCATED);
        if (!existing.isEmpty()) {
            return new AllocationRes.ResultDto(outboundOrder, existing);
        }
        // 3. 할당할 수 있는 상태인지 확인
        if (!outboundOrder.getStatus().isModifiable()) {
            throw new ApiException(ErrorCode.INVALID_STATE, "할당할 수 없는 상태의 출고 요청입니다.");
        }
        // 4. 라인을 productId 오름차순으로 처리 (데드락 방지)
        LocalDate baseDate = outboundOrder.getRequestedDate().toLocalDate();    // 만료 판정일 = 출고 요청일
        List<OutboundLine> lines = outboundOrder.getLines().stream()
                .sorted(Comparator.comparing(OutboundLine::getProductId)).toList();
        // 리콜 중인 LOT는 후보에서 뺀다
        Set<Long> recalledLotIds = lotRecallRepository
                .findActive(organizationId).stream()
                .map(recall -> recall.getInventoryLot().getId())
                .collect(Collectors.toSet());
        List<Allocation> allocations = new ArrayList<>();
        boolean fullyAllocated = true;
        for (OutboundLine line : lines) {
            // 4-1. 후보 재고를 잠금과 함께 조회
            AllocationStockPort.StockCandidates stockCandidates = allocationStockPort
                    .getCandidatesForUpdate(organizationId, line.getProductId());
            List<FefoAllocator.Candidate> candidates = stockCandidates.candidates().stream()
                    .filter(candidate -> !recalledLotIds.contains(candidate.inventoryLotId()))
                    .toList();
            // 4-2. FEFO 계산: LOT별 배정 수량(picks)과 부족 수량(shortage)
            FefoAllocator.Result result = fefoAllocator.allocate(line.getRequestedQuantity(),
                    candidates, baseDate, stockCandidates.minShippableDays());
            // 4-3. 재고 반영 + Allocation 생성
            for (FefoAllocator.Pick pick : result.picks()) {
                allocationStockPort.allocate(organizationId, userId, pick.inventoryBalanceId(), pick.quantity());
                allocations.add(Allocation.create(outboundOrder, line, pick.inventoryBalanceId(), pick.inventoryLotId(), pick.quantity()));
            }
            if (result.shortage() > 0) {
                fullyAllocated = false;
            }
        }
        // 5. 저장하고 출고 요청 상태 변경 (전부 할당 ALLOCATED, 부족 WAITING_STOCK)
        List<Allocation> saved = allocationRepository.saveAll(allocations);
        // 전부 할당되면 피킹 작업 생성
        if (fullyAllocated) {
            pickingService.createTask(outboundOrder, saved);
        }
        outboundOrder.applyAllocationResult(fullyAllocated);
        publishAudit(organizationId, userId, "OUTBOUND_ALLOCATED", outboundOrder, "할당", saved);
        return new AllocationRes.ResultDto(outboundOrder, saved);
    }

    // 할당 해제: 할당한 수량을 가용 재고로 되돌리고 출고 요청을 REQUESTED로 바꾼다.
    @Transactional
    public AllocationRes.ResultDto release(Long organizationId, Long userId, Long outboundOrderId) {
        // 1. 출고 요청을 조직 범위에서 잠그고 조회
        OutboundOrder outboundOrder = outboundOrderRepository.findForUpdate(outboundOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
        // 2. 해제할 할당을 잠그고 조회 (검수 중이면 피킹을 마친 할당)
        boolean inspecting = outboundOrder.getStatus() == OutboundStatus.INSPECTING;
        List<Allocation> existing = allocationRepository.findForUpdateByOutboundOrderIdAndAllocationStatus(
                outboundOrderId, inspecting ? AllocationStatus.PICKED : AllocationStatus.ALLOCATED);
        if (existing.isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_STATE, "해제할 할당이 없습니다");
        }
        // 3. inventoryBalanceId 오름차순으로 처리 (데드락 방지)
        List<Allocation> allocations = existing.stream().sorted(Comparator.comparing(Allocation::getInventoryBalanceId)).toList();
        // 피킹 작업 정리 (재고를 되돌리기 전에 검사)
        if (inspecting) {
            // 검수 중 해제는 확정할 수 없는 요청(출고 기준 미달 LOT)만 허용한다
            if (shippabilityChecker.allShippable(organizationId, outboundOrder, pickingService.getLines(outboundOrder))) {
                throw new ApiException(ErrorCode.INVALID_STATE, "검수 중인 출고 요청은 출고 기준에 미달한 LOT가 있을 때만 해제할 수 있습니다.");
            }
            pickingService.removeCompleted(outboundOrder);
            shippingInspectionService.invalidatePassed(outboundOrder);
        } else {
            pickingService.removeNotStarted(outboundOrder);
        }
        // 재고를 되돌리고 RELEASED로 변경
        for (Allocation allocation : allocations) {
            allocationStockPort.release(organizationId, userId, allocation.getInventoryBalanceId(), allocation.getQuantity());
            allocation.release();
        }
        // 4. 출고 요청 상태를 REQUESTED로 되돌림
        outboundOrder.releaseAllocation();
        publishAudit(organizationId, userId, "OUTBOUND_ALLOCATION_RELEASED", outboundOrder, "할당 해제", allocations);
        return new AllocationRes.ResultDto(outboundOrder, allocations);
    }

    // 할당·해제 감사 로그: 같은 트랜잭션에서 남아 작업이 롤백되면 함께 사라진다.
    private void publishAudit(Long organizationId, Long userId, String action, OutboundOrder outboundOrder,
                              String label, List<Allocation> allocations) {
        int quantity = allocations.stream().mapToInt(Allocation::getQuantity).sum();
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                action,
                "OutboundOrder",
                outboundOrder.getId(),
                label + " 수량 " + quantity + ", 출고 요청 상태: " + outboundOrder.getStatus()
        ));
    }

    // 할당 결과 조회: 없거나 다른 조직의 요청이면 404, 할당이 없으면 빈 목록
    public List<AllocationRes.AllocationDto> getAllocations(Long organizationId, Long outboundOrderId) {
        outboundOrderRepository.findDetail(outboundOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
        return allocationRepository.findByOutboundOrderIdAndOutboundOrderOrganizationId(outboundOrderId, organizationId)
                .stream().map(AllocationRes.AllocationDto::new).toList();
    }
}
