package com.foodlogistics.outbound.allocation;

import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalanceRepository;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLotRepository;
import com.foodlogistics.outbound.lotRecall.LotRecallRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundLine;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundRequestDatePolicy;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import com.foodlogistics.outbound.picking.PickingLine;
import com.foodlogistics.outbound.picking.PickingService;
import com.foodlogistics.outbound.shipment.ShippabilityChecker;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
    private final Clock outboundClock;
    private final InventoryBalanceRepository inventoryBalanceRepository;
    private final InventoryLotRepository inventoryLotRepository;

    // 라인 하나의 FEFO 계산 결과
    private record LinePlan(OutboundLine line, FefoAllocator.Result result) { }

    // 만료 판정일, 출고 요청일과 오늘 중 늦은 날
    private LocalDate baseDate(OutboundOrder order) {
        return OutboundRequestDatePolicy.stockBaseDate(order.getRequestedDate().toLocalDate(),
                LocalDate.now(outboundClock));
    }

    // 재고 수량, Allocation, 피킹, 출고 요청 상태는 바꾸지 않음
    private List<LinePlan> plan(Long organizationId, OutboundOrder outboundOrder, boolean lockStock) {
        // 라인을 productId 오름차순으로 처리 (데드락 방지)
        LocalDate baseDate = baseDate(outboundOrder);
        List<OutboundLine> lines = outboundOrder.getLines().stream()
                .sorted(Comparator.comparing(OutboundLine::getProductId)).toList();
        // 리콜 중인 LOT는 후보에서 뺀다
        Set<Long> recalledLotIds = lotRecallRepository
                .findActive(organizationId).stream()
                .map(recall -> recall.getInventoryLot().getId())
                .collect(Collectors.toSet());
        List<LinePlan> plans = new ArrayList<>();
        for (OutboundLine line : lines) {
            AllocationStockPort.StockCandidates stockCandidates = lockStock
                    ? allocationStockPort.getCandidatesForUpdate(organizationId, line.getProductId())
                    : allocationStockPort.getCandidates(organizationId, line.getProductId());
            List<FefoAllocator.Candidate> candidates = stockCandidates.candidates().stream()
                    .filter(candidate -> !recalledLotIds.contains(candidate.inventoryLotId()))
                    .toList();
            // FEFO 계산: LOT별 배정 수량(picks)과 부족 수량(shortage)
            FefoAllocator.Result result = fefoAllocator.allocate(line.getRequestedQuantity(),
                    candidates, baseDate, stockCandidates.minShippableDays());
            plans.add(new LinePlan(line, result));
        }
        return plans;
    }

    // 할당 미리 보기: 어느 LOT에서 몇 개가 잡힐지 저장 없이 계산한다.
    public AllocationRes.PreviewDto preview(Long organizationId, Long outboundOrderId) {
        OutboundOrder outboundOrder = outboundOrderRepository.findDetail(outboundOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
        // 이미 할당이 있으면 미리 볼 것이 없다. 할당 결과 조회나 해제 후 재할당을 쓴다.
        if (!allocationRepository.findByOutboundOrderIdAndAllocationStatus(outboundOrderId, AllocationStatus.ALLOCATED).isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_STATE, "이미 할당된 출고 요청입니다. 할당 결과 조회를 사용하세요.");
        }
        if (!outboundOrder.getStatus().isModifiable()) {
            throw new ApiException(ErrorCode.INVALID_STATE, "할당할 수 없는 상태의 출고 요청입니다.");
        }
        List<AllocationRes.PreviewLineDto> lines = plan(organizationId, outboundOrder, false).stream()
                .map(linePlan -> {
                    FefoAllocator.Result result = linePlan.result();
                    int requested = linePlan.line().getRequestedQuantity();
                    List<AllocationRes.PreviewPickDto> picks = result.picks().stream()
                            .map(pick -> new AllocationRes.PreviewPickDto(pick.inventoryBalanceId(), pick.inventoryLotId(),
                                    pick.expirationDate(), pick.fefoRank(), pick.remainingDays(), pick.quantity()))
                            .toList();
                    return new AllocationRes.PreviewLineDto(linePlan.line().getId(), linePlan.line().getProductId(),
                            requested, requested - result.shortage(), result.shortage(), picks);
                }).toList();
        boolean fullyAllocatable = lines.stream().allMatch(line -> line.shortage() == 0);
        return new AllocationRes.PreviewDto(outboundOrder.getId(), outboundOrder.getStatus(), fullyAllocatable,
                LocalDateTime.now(outboundClock), lines);
    }

    // 할당 실행: 유통기한이 빠른 LOT부터 할당한다. (FEFO)
    // 잠금 대기 뒤 최신 재고를 읽기 위한 격리 수준
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AllocationRes.ResultDto allocate(Long organizationId, Long userId, Long outboundOrderId) {
        // 1. 출고 요청을 조직 범위에서 잠그고 조회
        OutboundOrder outboundOrder = outboundOrderRepository.findForUpdate(outboundOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
        // 2. 이미 ALLOCATED 할당이 있으면 기존 결과 반환 (멱등성)
        List<Allocation> existing = allocationRepository.findByOutboundOrderIdAndAllocationStatus(outboundOrderId, AllocationStatus.ALLOCATED);
        if (!existing.isEmpty()) {
            return resultOf(organizationId, outboundOrder, existing);
        }
        // 3. 할당할 수 있는 상태인지 확인
        if (!outboundOrder.getStatus().isModifiable()) {
            throw new ApiException(ErrorCode.INVALID_STATE, "할당할 수 없는 상태의 출고 요청입니다.");
        }
        // 4. FEFO 계산: 후보 재고를 잠그며 라인별 배정 수량(picks)과 부족 수량(shortage)을 구한다.
        List<LinePlan> plans = plan(organizationId, outboundOrder, true);
        // 4-1. 재고 반영 + Allocation 생성
        List<Allocation> allocations = new ArrayList<>();
        boolean fullyAllocated = true;
        for (LinePlan linePlan : plans) {
            for (FefoAllocator.Pick pick : linePlan.result().picks()) {
                allocationStockPort.allocate(organizationId, userId, outboundOrderId, pick.inventoryBalanceId(), pick.quantity());
                allocations.add(Allocation.create(outboundOrder, linePlan.line(),
                        inventoryBalanceRepository.getReferenceById(pick.inventoryBalanceId()),
                        inventoryLotRepository.getReferenceById(pick.inventoryLotId()), pick.quantity()));
            }
            if (linePlan.result().shortage() > 0) {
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
        return resultOf(organizationId, outboundOrder, saved);
    }

    // 할당 해제: 할당한 수량을 가용 재고로 되돌리고 출고 요청을 REQUESTED로 바꾼다.
    // 묶음 잠금 뒤 최신 작업 목록을 읽기 위한 격리 수준
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AllocationRes.ResultDto release(Long organizationId, Long userId, Long outboundOrderId) {
        // 1. 출고 요청을 조직 범위에서 잠그고 조회
        OutboundOrder outboundOrder = outboundOrderRepository.findForUpdate(outboundOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
        // 2. 해제할 할당 조회 (검수 중이면 피킹을 마친 할당), 1의 잠금으로 보호
        boolean inspecting = outboundOrder.getStatus() == OutboundStatus.INSPECTING;
        List<Allocation> existing = allocationRepository.findByOutboundOrderIdAndAllocationStatus(
                outboundOrderId, inspecting ? AllocationStatus.PICKED : AllocationStatus.ALLOCATED);
        if (existing.isEmpty()) {
            throw new ApiException(ErrorCode.INVALID_STATE, "해제할 할당이 없습니다");
        }
        // 3. 할당과 같은 재고 잠금 순서로 처리 (데드락 방지)
        List<Allocation> allocations = existing.stream().sorted(Allocation.STOCK_LOCK_ORDER).toList();
        // 피킹 작업 정리 (재고를 되돌리기 전에 검사)
        if (inspecting) {
            // 검수 중 해제는 확정 불가 요청만 허용
            List<PickingLine> pickingLines = pickingService.getLines(outboundOrder);
            boolean nothingPicked = pickingLines.stream().mapToInt(PickingLine::getQuantity).sum() == 0;
            if (!nothingPicked && shippabilityChecker.allShippable(organizationId, outboundOrder, pickingLines)) {
                throw new ApiException(ErrorCode.INVALID_STATE,
                        "검수 중인 출고 요청은 담은 상품이 없거나 출고 기준에 미달한 LOT가 있을 때만 해제할 수 있습니다.");
            }
            pickingService.removeCompleted(outboundOrder);
            shippingInspectionService.invalidatePassed(outboundOrder,
                    nothingPicked ? "실출고 수량 없음으로 할당 해제" : "출고 기준 미달로 할당 해제");
        } else {
            pickingService.removeNotStarted(outboundOrder);
        }
        // 4. 재고와 출고 요청 상태를 되돌림
        returnStock(organizationId, userId, outboundOrder, allocations, "OUTBOUND_ALLOCATION_RELEASED", "할당 해제");
        return resultOf(organizationId, outboundOrder, allocations);
    }

    // 재고를 되돌려 할당을 RELEASED로, 출고 요청을 REQUESTED로 바꾸고 감사 로그를 남긴다.
    private void returnStock(Long organizationId, Long userId, OutboundOrder outboundOrder,
                             List<Allocation> allocations, String action, String label) {
        for (Allocation allocation : allocations) {
            allocationStockPort.release(organizationId, userId, outboundOrder.getId(),
                    allocation.getInventoryBalanceId(), allocation.getQuantity());
            allocation.release();
        }
        outboundOrder.releaseAllocation();
        publishAudit(organizationId, userId, action, outboundOrder, label, allocations);
    }

    // 기준 시각보다 먼저 재고 일부만 잡은 요청의 할당을 푼다. 풀었으면 원래 할당한 사용자를 돌려준다.
    // 잠금을 얻은 뒤 다시 확인하므로, 그사이 사람이 풀었거나 다시 할당한 요청은 건드리지 않는다.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Optional<Long> releaseExpiredPartial(Long organizationId, Long outboundOrderId, LocalDateTime allocatedBefore) {
        OutboundOrder outboundOrder = outboundOrderRepository.findForUpdate(outboundOrderId, organizationId).orElse(null);
        if (outboundOrder == null || outboundOrder.getStatus() != OutboundStatus.WAITING_STOCK) {
            return Optional.empty();
        }
        List<Allocation> allocations = allocationRepository
                .findByOutboundOrderIdAndAllocationStatus(outboundOrderId, AllocationStatus.ALLOCATED).stream()
                .sorted(Allocation.STOCK_LOCK_ORDER).toList();
        if (allocations.stream().noneMatch(allocation -> allocation.getCreatedAt().isBefore(allocatedBefore))) {
            return Optional.empty();
        }
        // 거래 이력과 감사 로그에는 사용자가 꼭 있어야 해서, 할당한 사용자로 남기고 자동 해제임을 적는다.
        Long userId = allocationRepository
                .findLastAllocatorId(allocations.getFirst().getInventoryBalanceId(), outboundOrderId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "할당한 사용자를 찾을 수 없습니다."));
        returnStock(organizationId, userId, outboundOrder, allocations,
                "OUTBOUND_ALLOCATION_AUTO_RELEASED", "오래된 부분 할당 자동 해제");
        return Optional.of(userId);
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

    // 할당 결과 응답
    private AllocationRes.ResultDto resultOf(Long organizationId, OutboundOrder order, List<Allocation> allocations) {
        return new AllocationRes.ResultDto(order.getId(), order.getStatus(), toDtos(organizationId, order, allocations));
    }

    // 할당마다 유통기한, 유통기한 순번, 출고 요청일 기준 잔여 일수, LOT 번호를 채운다.
    private List<AllocationRes.AllocationDto> toDtos(Long organizationId, OutboundOrder order, List<Allocation> allocations) {
        if (allocations.isEmpty()) {
            return List.of();
        }
        Set<Long> lotIds = allocations.stream().map(Allocation::getInventoryLotId).collect(Collectors.toSet());
        Map<Long, LocalDate> expirations = allocationStockPort.getLotExpirations(organizationId, lotIds);
        Map<Long, String> lotNumbers = allocationStockPort.getLotNumbers(organizationId, lotIds);
        LocalDate baseDate = baseDate(order);

        Map<Allocation, Integer> ranks = new IdentityHashMap<>();
        allocations.stream()
                .filter(allocation -> expirations.containsKey(allocation.getInventoryLotId()))
                .collect(Collectors.groupingBy(allocation -> allocation.getOutboundLine().getId()))
                .values().forEach(group -> {
                    List<Allocation> sorted = group.stream()
                            .sorted(Comparator.comparing((Allocation a) -> expirations.get(a.getInventoryLotId()))
                                    .thenComparing(Allocation::getInventoryLotId)
                                    .thenComparing(Allocation::getInventoryBalanceId))
                            .toList();
                    for (int i = 0; i < sorted.size(); i++) {
                        ranks.put(sorted.get(i), i + 1);
                    }
                });

        return allocations.stream().map(allocation -> {
            LocalDate expirationDate = expirations.get(allocation.getInventoryLotId());
            if (expirationDate == null) {
                return new AllocationRes.AllocationDto(allocation);
            }
            return new AllocationRes.AllocationDto(allocation, expirationDate, ranks.get(allocation),
                    FefoAllocator.remainingDays(baseDate, expirationDate),
                    lotNumbers.get(allocation.getInventoryLotId()));
        }).toList();
    }

    // 재고 일부만 잡은 채 오래 기다리는 출고 요청. 서로 필요한 재고를 나눠 잡고 멈춘 요청을 찾는 데 쓴다.
    public List<AllocationRes.PartialAllocationDto> partialAllocations(Long organizationId, int minutes) {
        if (minutes < 1) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "대기 기준은 1분 이상이어야 합니다.");
        }
        LocalDateTime now = LocalDateTime.now(outboundClock);
        return allocationRepository.findPartialAllocations(organizationId, now.minusMinutes(minutes)).stream()
                .map(row -> new AllocationRes.PartialAllocationDto(row.outboundOrderId(), row.customerName(),
                        row.requestedDate(), row.allocatedQuantity(), row.allocatedAt(),
                        Duration.between(row.allocatedAt(), now).toMinutes()))
                .toList();
    }

    // 할당 결과 조회: 없거나 다른 조직의 요청이면 404, 할당이 없으면 빈 목록
    public List<AllocationRes.AllocationDto> getAllocations(Long organizationId, Long outboundOrderId) {
        OutboundOrder order = outboundOrderRepository.findDetail(outboundOrderId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
        List<Allocation> allocations = allocationRepository
                .findByOutboundOrderIdAndOutboundOrderOrganizationId(outboundOrderId, organizationId);
        return toDtos(organizationId, order, allocations);
    }
}
