package com.foodlogistics.inventory.domain.inventoryBalance;

import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface InventoryBalanceRepository extends JpaRepository<InventoryBalance, Long> {

    Optional<InventoryBalance> findByInventoryLotIdAndStorageLocationId(
            Long inventoryLotId,
            Long storageLocationId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<InventoryBalance> findForUpdateByInventoryLotIdAndStorageLocationId(
            Long inventoryLotId,
            Long storageLocationId
    );

    @Query(
            value = """
                SELECT b
                FROM InventoryBalance b
                JOIN FETCH b.inventoryLot l
                JOIN FETCH l.product p
                JOIN FETCH b.storageLocation s
                JOIN FETCH s.warehouse w
                WHERE p.organization.id = :organizationId
                AND w.organization.id = :organizationId
                AND (:quarantinedOnly = false OR b.quarantinedQuantity > 0)
                AND (:expiredBefore IS NULL OR (
                    l.expirationDate < :expiredBefore
                    AND (b.availableQuantity > 0
                         OR b.allocatedQuantity > 0
                         OR b.quarantinedQuantity > 0)
                ))
                """,
            countQuery = """
                SELECT COUNT(b)
                FROM InventoryBalance b
                JOIN b.inventoryLot l
                JOIN l.product p
                JOIN b.storageLocation s
                JOIN s.warehouse w
                WHERE p.organization.id = :organizationId
                AND w.organization.id = :organizationId
                AND (:quarantinedOnly = false OR b.quarantinedQuantity > 0)
                AND (:expiredBefore IS NULL OR (
                    l.expirationDate < :expiredBefore
                    AND (b.availableQuantity > 0
                         OR b.allocatedQuantity > 0
                         OR b.quarantinedQuantity > 0)
                ))
                """)
    Page<InventoryBalance> findByOrganizationId(
            @Param("organizationId") Long organizationId,
            @Param("quarantinedOnly") boolean quarantinedOnly,
            @Param("expiredBefore") LocalDate expiredBefore,
            Pageable pageable
    );

    @Query("""
            SELECT b
            FROM InventoryBalance b
            JOIN FETCH b.storageLocation s
            JOIN FETCH s.warehouse w
            WHERE b.inventoryLot.id = :inventoryLotId
            AND b.inventoryLot.product.organization.id = :organizationId
            AND w.organization.id = :organizationId
            ORDER BY w.code ASC, s.code ASC
            """)
    List<InventoryBalance>  findAllByLotIdAndOrganizationId(
            @Param("inventoryLotId") Long inventoryLotId,
            @Param("organizationId") Long organizationId
    );

    @Query(
            value = """
                SELECT b
                FROM InventoryBalance b
                JOIN FETCH b.inventoryLot l
                JOIN FETCH l.product p
                JOIN FETCH b.storageLocation s
                JOIN FETCH s.warehouse w
                WHERE p.organization.id = :organizationId
                AND w.organization.id = :organizationId
                AND l.expirationDate >= :today
                AND l.expirationDate <= timestampadd(day, p.imminentDays, :today)
                AND (b.availableQuantity > 0
                     OR b.allocatedQuantity > 0
                     OR b.quarantinedQuantity > 0)
                ORDER BY l.expirationDate ASC, b.id ASC
                """,
            countQuery = """
                SELECT COUNT(b)
                FROM InventoryBalance b
                JOIN b.inventoryLot l
                JOIN l.product p
                JOIN b.storageLocation s
                JOIN s.warehouse w
                WHERE p.organization.id = :organizationId
                AND w.organization.id = :organizationId
                AND l.expirationDate >= :today
                AND l.expirationDate <= timestampadd(day, p.imminentDays, :today)
                AND (b.availableQuantity > 0
                     OR b.allocatedQuantity > 0
                     OR b.quarantinedQuantity > 0)
                """
    )
    Page<InventoryBalance> findExpiringInventory(
            @Param("organizationId") Long organizationId,
            @Param("today") LocalDate today,
            Pageable pageable
    );

    // 할당 후보 조회 조건
    String CANDIDATE_CONDITION = """
            FROM InventoryBalance b
            WHERE b.availableQuantity > 0
            AND b.inventoryLot.id IN (
                SELECT l.id
                FROM InventoryLot l
                WHERE l.product.id = :productId
                AND l.product.organization.id = :organizationId
            )
            ORDER BY b.id ASC
            """;

    // 잠글 할당 후보 재고의 번호
    @Query("SELECT b.id " + CANDIDATE_CONDITION)
    List<Long> findCandidateIds(@Param("organizationId") Long organizationId,
                                @Param("productId") Long productId);

    // 할당 후보 재고를 잠그지 않고 조회
    @Query("SELECT b " + CANDIDATE_CONDITION)
    List<InventoryBalance> findCandidates(@Param("organizationId") Long organizationId,
                                          @Param("productId") Long productId);

    // balance id로 잠그며 조회
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<InventoryBalance> findForUpdateById(Long id);

    // 실사 대상 재고 일괄 조회
// 선택한 재고가 로그인 조직과 실사 대상 창고에 소속되어 있는지 확인한다.
    @Query("""
        SELECT b
        FROM InventoryBalance b
        JOIN b.inventoryLot l
        JOIN l.product p
        JOIN b.storageLocation s
        JOIN s.warehouse w
        WHERE b.id IN :inventoryBalanceIds
        AND p.organization.id = :organizationId
        AND w.organization.id = :organizationId
        AND w.id = :warehouseId
        ORDER BY b.id ASC
        """)
    List<InventoryBalance> findAllForStocktake(
            @Param("inventoryBalanceIds") List<Long> inventoryBalanceIds,
            @Param("organizationId") Long organizationId,
            @Param("warehouseId") Long warehouseId
    );

    // 재고가 놓인 보관 위치 ID를 오름차순으로 조회. 재고 엔티티는 읽지 않는다.
    @Query("""
        SELECT DISTINCT b.storageLocation.id
        FROM InventoryBalance b
        WHERE b.id IN :inventoryBalanceIds
        ORDER BY b.storageLocation.id
        """)
    List<Long> findStorageLocationIds(
            @Param("inventoryBalanceIds") Collection<Long> inventoryBalanceIds);

    // 상품에 남아 있는 실물 재고 잠금 조회
    @Query(value = """
        SELECT b.id
        FROM inventory_balance_tb b
        JOIN inventory_lot_tb l
          ON b.inventory_lot_id = l.id
        WHERE l.product_id = :productId
          AND (b.available_quantity > 0
               OR b.allocated_quantity > 0
               OR b.quarantined_quantity > 0)
        LIMIT 1
        FOR UPDATE
        """, nativeQuery = true)
    Optional<Long> findStockIdByProductIdForUpdate(
            @Param("productId") Long productId
    );

    // 보관 위치에 남아 있는 실물 재고 잠금 조회
    @Query(value = """
        SELECT b.id
        FROM inventory_balance_tb b
        WHERE b.storage_location_id = :locationId
          AND (b.available_quantity > 0
               OR b.allocated_quantity > 0
               OR b.quarantined_quantity > 0)
        LIMIT 1
        FOR UPDATE
        """, nativeQuery = true)
    Optional<Long> findStockIdByLocationIdForUpdate(
            @Param("locationId") Long locationId);

    // 이동 대상 LOT의 출발·도착 위치 재고 ID를 오름차순으로 조회
    @Query("""
        SELECT b.id
        FROM InventoryBalance b
        WHERE b.inventoryLot.id = :inventoryLotId
          AND b.storageLocation.id IN :locationIds
          AND b.inventoryLot.product.organization.id = :organizationId
          AND b.storageLocation.warehouse.organization.id = :organizationId
        ORDER BY b.id ASC
        """)
    List<Long> findBalanceIdsForMovement(
            @Param("inventoryLotId") Long inventoryLotId,
            @Param("locationIds") List<Long> locationIds,
            @Param("organizationId") Long organizationId);

    // 보관 위치별 LOT 재고 조회
    @EntityGraph(attributePaths = {
            "inventoryLot",
            "inventoryLot.product",
            "storageLocation",
            "storageLocation.warehouse"
    })
    @Query("""
        SELECT b
        FROM InventoryBalance b
        JOIN b.inventoryLot l
        JOIN l.product p
        JOIN b.storageLocation s
        JOIN s.warehouse w
        WHERE p.organization.id = :organizationId
          AND w.organization.id = :organizationId
          AND s.id = :locationId
          AND s.status <> :deletedStatus
          AND w.status <> :deletedStatus
          AND (:productId IS NULL OR p.id = :productId)
          AND (:lotNumber IS NULL OR l.lotNumber = :lotNumber)
          AND (:expirationFrom IS NULL OR l.expirationDate >= :expirationFrom)
          AND (:expirationTo IS NULL OR l.expirationDate <= :expirationTo)
          AND (:storageType IS NULL OR p.storageType = :storageType)
          AND (b.availableQuantity > 0
               OR b.allocatedQuantity > 0
               OR b.quarantinedQuantity > 0)
        ORDER BY l.expirationDate ASC, b.id ASC
        """)
    Page<InventoryBalance> findInventoryByLocation(
            @Param("organizationId") Long organizationId,
            @Param("locationId") Long locationId,
            @Param("productId") Long productId,
            @Param("lotNumber") String lotNumber,
            @Param("expirationFrom") LocalDate expirationFrom,
            @Param("expirationTo") LocalDate expirationTo,
            @Param("storageType") StorageType storageType,
            @Param("deletedStatus") InventoryStatus deletedStatus,
            Pageable pageable
    );

}
