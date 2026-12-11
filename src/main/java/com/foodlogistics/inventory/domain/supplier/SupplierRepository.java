package com.foodlogistics.inventory.domain.supplier;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SupplierRepository extends JpaRepository<Supplier, Long> {

    boolean existsByOrganizationIdAndCode(Long organizationId, String code);

    Page<Supplier> findByOrganizationId(Long organizationId, Pageable pageable);
}
