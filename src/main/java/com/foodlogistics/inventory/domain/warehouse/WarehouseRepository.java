package com.foodlogistics.inventory.domain.warehouse;

import com.foodlogistics.inventory.domain.InventoryStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

public interface WarehouseRepository extends JpaRepository<Warehouse, Long> {

    boolean existsByOrganizationIdAndCode(Long organizationId, String code);

    Optional<Warehouse> findByIdAndOrganizationId(Long id, Long organizationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Warehouse> findForUpdateByIdAndOrganizationId(Long id, Long organizationId);

    Page<Warehouse> findAllByOrganizationIdAndStatusNot(Long organizationId, InventoryStatus status, Pageable pageable);
}
