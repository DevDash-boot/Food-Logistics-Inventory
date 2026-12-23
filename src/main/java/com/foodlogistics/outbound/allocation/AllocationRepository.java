package com.foodlogistics.outbound.allocation;

import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.outbound.picking.PickingLine;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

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

    // 출고 요청의 할당 목록 조회
    List<Allocation> findByOutboundOrderIdAndOutboundOrderOrganizationId(Long outboundOrderId, Long organizationId);

    // 출고 요청의 상태별 할당 조회
    List<Allocation> findByOutboundOrderIdAndAllocationStatus(Long outboundOrderId, AllocationStatus status);

    // 중복 할당 여부 확인
    boolean existsByOutboundOrderIdAndAllocationStatus(Long outboundOrderId, AllocationStatus status);

    // 해제 시 동시 수정 방지용 잠금 조회
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Allocation> findForUpdateByOutboundOrderIdAndAllocationStatus(Long outboundOrderId, AllocationStatus status);
}

