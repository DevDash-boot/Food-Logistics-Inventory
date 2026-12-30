package com.foodlogistics.demo;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.inbound.inbound_order.InboundOrderReq;
import com.foodlogistics.inbound.inbound_order.InboundOrderRes;
import com.foodlogistics.inbound.inbound_order.InboundOrderService;
import com.foodlogistics.inventory.domain.inventoryAdjustment.AdjustmentReasonType;
import com.foodlogistics.inventory.domain.inventoryAdjustment.InventoryAdjustmentService;
import com.foodlogistics.inventory.domain.inventoryAdjustment.dto.InventoryAdjustmentRequest;
import com.foodlogistics.inventory.domain.inventoryMovement.InventoryMovementService;
import com.foodlogistics.inventory.domain.inventoryMovement.dto.InventoryMovementRequest;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.stocktake.StocktakeService;
import com.foodlogistics.inventory.domain.stocktake.dto.StocktakeRequest;
import com.foodlogistics.inventory.domain.stocktake.dto.StocktakeResponse;
import com.foodlogistics.outbound.lotRecall.LotRecallReq;
import com.foodlogistics.outbound.lotRecall.LotRecallService;
import com.foodlogistics.outbound.picking.PickingReq;
import com.foodlogistics.outbound.picking.PickingRes;
import com.foodlogistics.outbound.picking.PickingService;
import com.foodlogistics.outbound.picking.PickingWaveReq;
import com.foodlogistics.outbound.picking.PickingWaveRes;
import com.foodlogistics.outbound.picking.PickingWaveService;
import com.foodlogistics.returnquality.disposal.InventoryDisposalRequestService;
import com.foodlogistics.returnquality.disposal.InventoryDisposalRequestSource;
import com.foodlogistics.returnquality.returnToSupplier.ReturnToSupplierReq;
import com.foodlogistics.returnquality.returnToSupplier.ReturnToSupplierService;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/// 시연용 부가 기능 데이터
@Component
@Profile("local")
@ConditionalOnProperty(name = "app.demo-data.enabled", havingValue = "true")
@RequiredArgsConstructor
class DemoFeatureData {

    private final InboundOrderService inboundOrderService;
    private final ReturnToSupplierService returnToSupplierService;
    private final PickingService pickingService;
    private final PickingWaveService pickingWaveService;
    private final LotRecallService lotRecallService;
    private final StocktakeService stocktakeService;
    private final InventoryAdjustmentService inventoryAdjustmentService;
    private final InventoryDisposalRequestService disposalRequestService;
    private final InventoryMovementService inventoryMovementService;
    private final EntityManager entityManager;
    private final DemoHistory history;
    private final Clock clock;

    // 취소, 검수 대기, 부분 합격, 불합격 입고와 공급사 반송
    void inboundCases(JwtPrincipal principal, Long supplierId, Long productId) {
        for (int i = 0; i < 2; i++) {
            InboundOrderRes.InboundRes cancelled = inbound(principal, supplierId, productId);
            inboundOrderService.cancel(principal, cancelled.inboundOrderId());
            inspect(principal, supplierId, productId, 40, 0);
            inspect(principal, supplierId, productId, 35, 5);
            Long confirmed = inspect(principal, supplierId, productId, 30, 10);
            inboundOrderService.confirm(principal, confirmed);
            Long failed = inspect(principal, supplierId, productId, 0, 40);
            returnToSupplier(principal, failed, i == 0 ? 40 : 15);
        }
    }

    private InboundOrderRes.InboundRes inbound(JwtPrincipal principal, Long supplierId, Long productId) {
        return inboundOrderService.createOrder(principal, new InboundOrderReq.OrderReq(
                supplierId, LocalDate.now(clock), List.of(new InboundOrderReq.LineReq(40, productId))));
    }

    // 냉장 상품 기준 검수
    private Long inspect(JwtPrincipal principal, Long supplierId, Long productId, int pass, int fail) {
        InboundOrderRes.InboundRes inbound = inbound(principal, supplierId, productId);
        LocalDateTime manufactured = LocalDateTime.now(clock).minusDays(1);
        inboundOrderService.startInspection(principal, inbound.inboundOrderId());
        inboundOrderService.inspection(principal, new InboundOrderReq.OrderInspectionReq(
                inbound.lines().stream()
                        .map(l -> new InboundOrderReq.InspectionReq(l.inboundLineId(), List.of(
                                new InboundOrderReq.LotInspectionReq(40, manufactured, manufactured.plusDays(60),
                                        fail > 0 ? "포장 파손" : null, new BigDecimal("4"), pass, fail))))
                        .toList()), inbound.inboundOrderId());
        return inbound.inboundOrderId();
    }

    private void returnToSupplier(JwtPrincipal principal, Long inboundOrderId, int quantity) {
        entityManager.flush();
        Long holdId = entityManager.createQuery(
                        "select q.id from QualityHold q where q.inboundOrder.id = :id", Long.class)
                .setParameter("id", inboundOrderId)
                .getSingleResult();
        returnToSupplierService.returnToSupplier(principal,
                new ReturnToSupplierReq.ReturnReq(holdId, quantity, "입고 불합격 반송", 40), inboundOrderId);
    }

    // 대기, 진행, 완료 묶음
    void pickingWaves(Long orgId, Long userId, Long staffId, List<Long> orderIds) {
        List<Long> taskIds = orderIds.stream()
                .map(orderId -> pickingService.search(orgId, null, orderId, null, PageRequest.of(0, 1))
                        .content().get(0).id())
                .toList();
        pickingWaveService.create(orgId, userId, new PickingWaveReq.CreateDto(taskIds.subList(0, 2)));
        Long started = pickingWaveService.create(orgId, userId,
                new PickingWaveReq.CreateDto(taskIds.subList(2, 4))).id();
        pickingWaveService.start(orgId, staffId, started);
        Long completed = pickingWaveService.create(orgId, userId,
                new PickingWaveReq.CreateDto(taskIds.subList(4, 6))).id();
        PickingWaveRes.WaveDto wave = pickingWaveService.start(orgId, staffId, completed);
        pickingWaveService.complete(orgId, staffId, completed, new PickingWaveReq.CompleteDto(wave.tasks().stream()
                .flatMap(task -> task.lines().stream())
                .map(l -> new PickingReq.LineDto(l.id(), l.allocatedQuantity(), null))
                .toList()));
    }

    // 리콜 중 3건, 해제 2건. 처리 중인 출고가 잡은 LOT는 제외
    void lotRecalls(Long orgId, Long userId, List<Long> shippedLotIds) {
        entityManager.flush();
        Set<Long> inUse = new HashSet<>(entityManager.createQuery(
                        "select a.inventoryLot.id from Allocation a where a.allocationStatus in ("
                                + "com.foodlogistics.outbound.allocation.AllocationStatus.ALLOCATED, "
                                + "com.foodlogistics.outbound.allocation.AllocationStatus.PICKED)", Long.class)
                .getResultList());
        List<Long> lotIds = shippedLotIds.stream().filter(id -> !inUse.contains(id)).limit(5).toList();
        for (int i = 0; i < lotIds.size(); i++) {
            Long recallId = lotRecallService.register(orgId, userId,
                            new LotRecallReq.CreateDto(lotIds.get(i), i < 3 ? "제조사 자진 회수" : "표시 사항 확인"))
                    .recall().id();
            if (i >= 3) {
                lotRecallService.release(orgId, userId, recallId);
            }
        }
    }

    // 지난 9일의 완료 18건, 지금 진행 중 2건, 요청 2건, 취소 2건
    void movements(Long orgId, Long userId, Map<StorageType, Long> targets) {
        entityManager.flush();
        List<Object[]> sources = entityManager.createQuery(
                        "select b.inventoryLot.id, b.storageLocation.id, b.inventoryLot.product.storageType "
                                + "from InventoryBalance b where b.availableQuantity > 10 "
                                + "and b.inventoryLot.expirationDate > :today and not exists (select r.id from LotRecall r "
                                + "where r.inventoryLot = b.inventoryLot and r.active = true) order by b.id",
                        Object[].class)
                .setParameter("today", LocalDate.now(clock))
                .setMaxResults(24)
                .getResultList();
        for (int i = 0; i < sources.size(); i++) {
            Object[] source = sources.get(i);
            int index = i;
            history.at(i < 18 ? LocalDateTime.now(clock).minusDays(9 - i / 2) : null, () -> {
                Long id = inventoryMovementService.addMovement(orgId, userId, new InventoryMovementRequest.AddMovement(
                        (Long) source[0], (Long) source[1], targets.get((StorageType) source[2]), 5,
                        "보관 구역 정리")).getId();
                entityManager.flush();
                if (index < 20) {
                    inventoryMovementService.startMovement(orgId, userId, id);
                    entityManager.flush();
                }
                if (index < 18) {
                    inventoryMovementService.completeMovement(orgId, userId, id);
                } else if (index >= 22) {
                    inventoryMovementService.cancelMovement(orgId, userId, id);
                }
                entityManager.flush();
                return id;
            });
        }
    }

    // 해당 위치 LOT의 유통기한을 어제로 변경
    void expireLot(Long productId, Long locationId) {
        entityManager.flush();
        entityManager.createQuery("update InventoryLot l set l.expirationDate = :date where l.product.id = :product "
                        + "and l.id in (select b.inventoryLot.id from InventoryBalance b "
                        + "where b.storageLocation.id = :location)")
                .setParameter("date", LocalDate.now(clock).minusDays(1))
                .setParameter("product", productId)
                .setParameter("location", locationId)
                .executeUpdate();
        entityManager.clear();
    }

    // 유통기한 만료 재고의 폐기 요청, 대기, 승인, 반려, 폐기 완료
    void disposalRequests(Long orgId, Long userId, Long expiredLocationId) {
        entityManager.flush();
        entityManager.createQuery("update InventoryLot l set l.expirationDate = :date where l.id in "
                        + "(select b.inventoryLot.id from InventoryBalance b where b.storageLocation.id = :location)")
                .setParameter("date", LocalDate.now(clock).minusDays(1))
                .setParameter("location", expiredLocationId)
                .executeUpdate();
        entityManager.clear();
        List<Long> balanceIds = entityManager.createQuery(
                        "select b.id from InventoryBalance b where b.storageLocation.id = :location order by b.id",
                        Long.class)
                .setParameter("location", expiredLocationId)
                .getResultList();
        // 마지막 1건은 요청 전 만료 재고
        for (int i = 0; i < balanceIds.size() - 1; i++) {
            Long requestId = disposalRequestService.createRequest(orgId, userId, balanceIds.get(i),
                    "demo-disposal-" + balanceIds.get(i), 10, "유통기한 만료",
                    InventoryDisposalRequestSource.MANUAL).getId();
            if (i % 4 == 1) {
                disposalRequestService.approve(orgId, userId, requestId);
            } else if (i % 4 == 2) {
                disposalRequestService.reject(orgId, userId, requestId, "실물 확인 후 재요청");
            } else if (i % 4 == 3) {
                disposalRequestService.approve(orgId, userId, requestId);
                disposalRequestService.process(orgId, userId, requestId, 10);
            }
        }
    }

    // 지금 진행 중 2건, 지난 7일의 완료 2건과 조정 완료 4건 실사
    void stocktakes(Long orgId, Long userId, Long warehouseId) {
        entityManager.flush();
        List<Long> balanceIds = entityManager.createQuery(
                        "select b.id from InventoryBalance b where b.availableQuantity > 10 "
                                + "and b.inventoryLot.expirationDate > :today order by b.id", Long.class)
                .setParameter("today", LocalDate.now(clock))
                // 앞쪽은 재고 이동에 쓴 재고
                .setFirstResult(30)
                .setMaxResults(24)
                .getResultList();
        for (int i = 0; i < 8; i++) {
            List<Long> targets = balanceIds.subList(i * 3, i * 3 + 3);
            if (i < 2) {
                stocktakeService.addStocktake(orgId, new StocktakeRequest.AddStocktake(warehouseId, targets));
                continue;
            }
            boolean adjusted = i >= 4;
            history.at(LocalDateTime.now(clock).minusDays(9 - i), () -> {
                StocktakeResponse.Detail detail = count(orgId, warehouseId, targets);
                if (adjusted) {
                    adjust(orgId, userId, detail);
                }
                return detail;
            });
        }
    }

    private void adjust(Long orgId, Long userId, StocktakeResponse.Detail detail) {
        for (StocktakeResponse.LineItem line : detail.lines()) {
            if (line.remainingQuantity() == 0) {
                continue;
            }
            entityManager.flush();
            entityManager.clear();
            inventoryAdjustmentService.addAdjustment(orgId, userId, new InventoryAdjustmentRequest.AddAdjustment(
                    detail.id(), line.stocktakeLineId(), line.remainingQuantity(),
                    AdjustmentReasonType.LOSS, "실사 차이 반영", UUID.randomUUID()));
        }
    }

    // 첫 재고만 1개 부족
    private StocktakeResponse.Detail count(Long orgId, Long warehouseId, List<Long> balanceIds) {
        Long id = stocktakeService.addStocktake(orgId,
                new StocktakeRequest.AddStocktake(warehouseId, balanceIds)).getId();
        entityManager.flush();
        List<StocktakeResponse.LineItem> lines = stocktakeService.getStocktakeDetail(orgId, id).lines();
        Long shortLineId = lines.get(0).stocktakeLineId();
        StocktakeResponse.Detail detail = stocktakeService.completeStocktake(orgId, id,
                new StocktakeRequest.CompleteStocktake(lines.stream()
                        .map(line -> new StocktakeRequest.CountLine(line.stocktakeLineId(),
                                line.systemQuantity() - (line.stocktakeLineId().equals(shortLineId) ? 1 : 0)))
                        .toList()));
        entityManager.flush();
        return detail;
    }
}
