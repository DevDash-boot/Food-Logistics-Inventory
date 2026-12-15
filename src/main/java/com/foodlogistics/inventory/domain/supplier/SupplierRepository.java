package com.foodlogistics.inventory.domain.supplier;

import com.foodlogistics.inventory.domain.InventoryStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;

public interface SupplierRepository extends JpaRepository<Supplier, Long> {

    boolean existsByOrganizationIdAndCode(Long organizationId, String code);

    Page<Supplier> findByOrganizationIdAndStatusNot(
            Long organizationId,
            InventoryStatus status,
            Pageable pageable
    );

    Optional<Supplier> findByIdAndOrganizationId(Long id, Long organizationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Supplier> findForUpdateByIdAndOrganizationId(Long id, Long organizationId);
}
