package com.foodlogistics.inventory.domain.inventoryAdjustment;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface InventoryAdjustmentRepository
        extends JpaRepository<InventoryAdjustment, Long> {

    // 실사 상세별 재고 조정 이력 조회
    // 승인자 정보를 함께 조회하여 N+1 문제 방지
    @Query("""
            SELECT a
            FROM InventoryAdjustment a
            JOIN FETCH a.approver u
            WHERE a.stocktakeLine.id = :stocktakeLineId
              AND a.stocktakeLine.stocktake.organization.id = :organizationId
              AND u.organization.id = :organizationId
            ORDER BY a.id ASC
            """)
    List<InventoryAdjustment> findAllByStocktakeLineIdAndOrganizationId(
            @Param("stocktakeLineId") Long stocktakeLineId,
            @Param("organizationId") Long organizationId
    );

    // 동일한 조정 요청의 중복 처리 여부 확인
    boolean existsByRequestId(String requestId);
}