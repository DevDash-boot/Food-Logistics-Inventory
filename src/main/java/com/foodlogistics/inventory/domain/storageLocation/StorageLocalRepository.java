package com.foodlogistics.inventory.domain.storageLocation;

import com.foodlogistics.inventory.domain.InventoryStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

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
}
