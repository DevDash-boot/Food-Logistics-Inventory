package com.foodlogistics.inventory.domain.StorageLocation;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface StorageLocalRepository extends JpaRepository<StorageLocation, Long> {

    boolean existsByWarehouseIdAndCode(Long warehouseId, String code);

    Page<StorageLocation> findByWarehouseId(Long warehouseId, Pageable pageable);

    Optional<StorageLocation> findByIdAndWarehouseId(Long id, Long warehouseId);
}
