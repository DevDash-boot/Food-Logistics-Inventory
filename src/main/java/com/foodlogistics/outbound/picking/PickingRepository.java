package com.foodlogistics.outbound.picking;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PickingRepository extends JpaRepository<PickingTask, Long> {

    // 출고 요청의 피킹 작업 조회 (요청 1건당 작업 1건)
    Optional<PickingTask> findByOutboundOrderId(Long outboundOrderId);

    // 목록 검색
    @Query("""
            select pt from PickingTask pt
            where pt.outboundOrder.organization.id = :organizationId
            and (:status is null or pt.status = :status)
            and (:outboundOrderId is null or pt.outboundOrder.id = :outboundOrderId)
            """)
    Page<PickingTask> search(@Param("organizationId") Long organizationId,
                             @Param("status") PickingStatus status,
                             @Param("outboundOrderId") Long outboundOrderId,
                             Pageable pageable);

    // 출고 요청 ID만 조회
    @Query("""
            select pt.outboundOrder.id from PickingTask pt
            where pt.id = :id
            and pt.outboundOrder.organization.id = :organizationId
            """)
    Optional<Long> findOutboundOrderId(@Param("id") Long id, @Param("organizationId") Long organizationId);

    // 작업 잠금 조회
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select pt from PickingTask pt
            where pt.id = :id
            and pt.outboundOrder.organization.id = :organizationId
            """)
    Optional<PickingTask> findForUpdate(@Param("id") Long id, @Param("organizationId") Long organizationId);
}
