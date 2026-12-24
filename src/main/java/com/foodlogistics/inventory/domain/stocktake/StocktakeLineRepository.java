package com.foodlogistics.inventory.domain.stocktake;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface StocktakeLineRepository
        extends JpaRepository<StocktakeLine, Long> {

    // 실사 상세 목록 조회
    // 상품, LOT, 보관 위치 정보를 함께 조회하여 N+1 문제 방지
    @Query("""
            SELECT sl
            FROM StocktakeLine sl
            JOIN FETCH sl.inventoryBalance b
            JOIN FETCH b.inventoryLot l
            JOIN FETCH l.product p
            JOIN FETCH b.storageLocation s
            WHERE sl.stocktake.id = :stocktakeId
              AND sl.stocktake.organization.id = :organizationId
              AND p.organization.id = :organizationId
              AND s.warehouse.id = sl.stocktake.warehouse.id
            ORDER BY sl.id ASC
            """)
    List<StocktakeLine> findAllByStocktakeIdAndOrganizationId(
            @Param("stocktakeId") Long stocktakeId,
            @Param("organizationId") Long organizationId
    );

    // 실사 완료 시 전체 실사 상세 잠금 조회
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<StocktakeLine> findAllForUpdateByStocktakeIdAndStocktakeOrganizationIdOrderByIdAsc(
            Long stocktakeId,
            Long organizationId
    );

    // 개별 재고 조정 승인 시 동일 실사 상세의 동시 수정 방지
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<StocktakeLine> findForUpdateByIdAndStocktakeIdAndStocktakeOrganizationId(
            Long id,
            Long stocktakeId,
            Long organizationId
    );
}