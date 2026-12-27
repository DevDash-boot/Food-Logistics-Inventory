package com.foodlogistics.outbound.allocation;

import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.outbound.picking.PickingLine;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface AllocationRepository extends JpaRepository<Allocation, Long> {

    // 우리 조직의 LOT 조회
    @Query("""
                select l from InventoryLot l
                where l.id = :lotId
                  and l.product.organization.id = :organizationId
            """)
    Optional<InventoryLot> findLot(Long lotId, Long organizationId);

    // 리콜 등록 직렬화용 LOT 잠금
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
                select l from InventoryLot l
                where l.id = :lotId
                  and l.product.organization.id = :organizationId
            """)
    Optional<InventoryLot> findLotForUpdate(Long lotId, Long organizationId);

    // LOT별 출고 확정 내역 조회
    @Query("""
                select pl from PickingLine pl
                join fetch pl.allocation a
                join fetch a.outboundOrder o
                join fetch o.customer
                where a.inventoryLot.id = :lotId
                  and a.allocationStatus = com.foodlogistics.outbound.allocation.AllocationStatus.SHIPPED
                  and o.organization.id = :organizationId
                  and pl.quantity > 0
                order by o.shippedAt desc, o.id desc
            """)
    List<PickingLine> findShippedLines(Long lotId, Long organizationId);

    // LOT를 잡고 있는 진행 중 할당 조회
    @Query("""
                select a from Allocation a
                join fetch a.outboundOrder o
                join fetch o.customer
                where a.inventoryLot.id = :lotId
                  and a.allocationStatus in (
                      com.foodlogistics.outbound.allocation.AllocationStatus.ALLOCATED,
                      com.foodlogistics.outbound.allocation.AllocationStatus.PICKED)
                  and o.organization.id = :organizationId
                order by o.requestedDate asc, o.id asc
            """)
    List<Allocation> findPendingAllocations(Long lotId, Long organizationId);

    // 재고 일부만 잡고 기다리는 출고 요청 한 줄
    record PartialAllocationRow(Long outboundOrderId, String customerName, LocalDateTime requestedDate,
                                long allocatedQuantity, LocalDateTime allocatedAt) {}

    // 기준 시각보다 먼저 재고를 잡고 아직 기다리는 출고 요청
    @Query("""
                select new com.foodlogistics.outbound.allocation.AllocationRepository$PartialAllocationRow(
                    o.id, c.name, o.requestedDate, sum(a.quantity), min(a.createdAt))
                from Allocation a
                join a.outboundOrder o
                join o.customer c
                where o.organization.id = :organizationId
                  and o.status = com.foodlogistics.outbound.outboundOrder.OutboundStatus.WAITING_STOCK
                  and a.allocationStatus = com.foodlogistics.outbound.allocation.AllocationStatus.ALLOCATED
                group by o.id, c.name, o.requestedDate
                having min(a.createdAt) < :allocatedBefore
                order by min(a.createdAt) asc, o.id asc
            """)
    List<PartialAllocationRow> findPartialAllocations(Long organizationId, LocalDateTime allocatedBefore);

    // 자동으로 풀 부분 할당 한 줄
    record ExpiredPartialRow(Long organizationId, Long outboundOrderId) {}

    // 기준 시각보다 먼저 재고 일부를 잡고 아직 기다리는 출고 요청 (모든 조직)
    @Query("""
                select distinct new com.foodlogistics.outbound.allocation.AllocationRepository$ExpiredPartialRow(
                    o.organization.id, o.id)
                from Allocation a
                join a.outboundOrder o
                where o.status = com.foodlogistics.outbound.outboundOrder.OutboundStatus.WAITING_STOCK
                  and a.allocationStatus = com.foodlogistics.outbound.allocation.AllocationStatus.ALLOCATED
                  and a.createdAt < :allocatedBefore
                order by o.organization.id asc, o.id asc
            """)
    List<ExpiredPartialRow> findExpiredPartials(LocalDateTime allocatedBefore);

    // 이 재고를 출고 요청에 마지막으로 할당한 사용자
    @Query("""
                select t.createdBy.id from InventoryTransaction t
                where t.inventoryBalance.id = :inventoryBalanceId
                  and t.type = com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionType.ALLOCATION
                  and t.referenceType = 'OUTBOUND_ORDER'
                  and t.referenceId = :outboundOrderId
                order by t.id desc
                limit 1
            """)
    Optional<Long> findLastAllocatorId(Long inventoryBalanceId, Long outboundOrderId);

    // 출고 요청의 할당 목록 조회
    List<Allocation> findByOutboundOrderIdAndOutboundOrderOrganizationId(Long outboundOrderId, Long organizationId);

    // 출고 요청의 상태별 할당 조회
    List<Allocation> findByOutboundOrderIdAndAllocationStatus(Long outboundOrderId, AllocationStatus status);

    // 중복 할당 여부 확인
    boolean existsByOutboundOrderIdAndAllocationStatus(Long outboundOrderId, AllocationStatus status);
}

