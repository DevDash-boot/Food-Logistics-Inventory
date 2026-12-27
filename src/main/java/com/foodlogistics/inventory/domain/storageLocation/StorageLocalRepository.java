package com.foodlogistics.inventory.domain.storageLocation;

import com.foodlogistics.inventory.domain.InventoryStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface StorageLocalRepository extends JpaRepository<StorageLocation, Long> {

    boolean existsByWarehouseIdAndCode(Long warehouseId, String code);

    Page<StorageLocation> findByWarehouseIdAndStatusNot(Long warehouseId, InventoryStatus status, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<StorageLocation> findForUpdateByIdAndWarehouseId(Long id, Long warehouseId);

    boolean existsByWarehouseIdAndStatusNot(Long warehouseId, InventoryStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @EntityGraph(attributePaths = {"warehouse"})
    Optional<StorageLocation> findForUpdateByIdAndWarehouseOrganizationId(
            Long id,
            Long organizationId
    );

    // 보관 위치 사용량을 DB에서 직접 증감한다.
    // 사용량이 0 미만이 되거나 최대 용량을 초과하면 갱신하지 않는다.
    @Modifying // 데이터 변경용 쿼리 명시
    @Query("""
        UPDATE StorageLocation s
        SET s.usedCapacity = s.usedCapacity + :quantityDelta
        WHERE s.id = :locationId
          AND s.warehouse.id = :warehouseId
          AND s.status = :status
          AND :quantityDelta >= (0 - s.usedCapacity)
          AND :quantityDelta <= (s.capacity - s.usedCapacity)
        """)
    int updateUsedCapacity(
            @Param("locationId") Long locationId,
            @Param("warehouseId") Long warehouseId,
            @Param("quantityDelta") int quantityDelta,
            @Param("status") InventoryStatus status
    );

    // 이동 요청 및 시작 시 조직에 속한 보관 위치 조회
    @EntityGraph(attributePaths = {"warehouse"})
    Optional<StorageLocation> findByIdAndWarehouseOrganizationId(
            Long id,
            Long organizationId
    );

    // 조직별 보관 위치 목록 조회 및 조건별 검색
    @EntityGraph(attributePaths = {"warehouse"})
    @Query("""
        SELECT s
        FROM StorageLocation s
        JOIN s.warehouse w
        WHERE w.organization.id = :organizationId
          AND w.status <> :deletedStatus
          AND s.status <> :deletedStatus
          AND (:warehouseId IS NULL OR w.id = :warehouseId)
          AND (:storageType IS NULL OR s.storageType = :storageType)
          AND (:status IS NULL OR s.status = :status)
        """)
    Page<StorageLocation> searchStorageLocations(
            @Param("organizationId") Long organizationId,
            @Param("warehouseId") Long warehouseId,
            @Param("storageType") StorageType storageType,
            @Param("status") InventoryStatus status,
            @Param("deletedStatus") InventoryStatus deletedStatus,
            Pageable pageable
    );
}
