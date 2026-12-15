package com.foodlogistics.inventory.domain.warehouse;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface WarehouseRepository extends JpaRepository<Warehouse, Long> {

    boolean existsByOrganizationIdAndCode(Long organizationId, String code);

    Optional<Warehouse> findByIdAndOrganizationId(Long id, Long organizationId);

    Page<Warehouse> findAllByOrganizationId(Long organizationId, Pageable pageable);
}
