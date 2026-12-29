package com.foodlogistics.dashboard;

import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;

// 화면 요약용 재고 합계 조회
public interface StockSummaryRepository extends Repository<InventoryBalance, Long> {

    // 만료 LOT는 가용·할당·격리에서 빼고 따로 합산
    @Query("""
            SELECT new com.foodlogistics.dashboard.StockSummaryRes(
                COALESCE(SUM(b.availableQuantity + b.allocatedQuantity + b.quarantinedQuantity), 0L),
                COALESCE(SUM(CASE WHEN l.expirationDate >= :today THEN b.availableQuantity ELSE 0 END), 0L),
                COALESCE(SUM(CASE WHEN l.expirationDate >= :today THEN b.allocatedQuantity ELSE 0 END), 0L),
                COALESCE(SUM(CASE WHEN l.expirationDate >= :today THEN b.quarantinedQuantity ELSE 0 END), 0L),
                COALESCE(SUM(CASE WHEN l.expirationDate < :today
                    THEN b.availableQuantity + b.allocatedQuantity + b.quarantinedQuantity ELSE 0 END), 0L),
                COALESCE(SUM(CASE WHEN l.expirationDate < :today
                    AND b.availableQuantity + b.allocatedQuantity + b.quarantinedQuantity > 0 THEN 1 ELSE 0 END), 0L))
            FROM InventoryBalance b
            JOIN b.inventoryLot l
            JOIN l.product p
            JOIN b.storageLocation s
            JOIN s.warehouse w
            WHERE p.organization.id = :organizationId
              AND w.organization.id = :organizationId
            """)
    StockSummaryRes summarize(@Param("organizationId") Long organizationId, @Param("today") LocalDate today);
}
