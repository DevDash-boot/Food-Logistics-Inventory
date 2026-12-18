package com.foodlogistics.inventory.domain.inventoryLot;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface InventoryLotRepository extends JpaRepository<InventoryLot , Long> {

    @EntityGraph(attributePaths = {"product"})
    List<InventoryLot> findByLotNumberAndProductOrganizationId(
            String lotNumber,
            Long organizationId
    );

    @EntityGraph(attributePaths = {"product"})
    Optional<InventoryLot> findByIdAndProductOrganizationId(
            Long id,
            Long organizationId
    );

}
