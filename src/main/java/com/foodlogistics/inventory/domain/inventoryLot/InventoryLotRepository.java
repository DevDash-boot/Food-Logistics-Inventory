package com.foodlogistics.inventory.domain.inventoryLot;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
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

    // 유통기한 조회용 목록 조회. 다른 조직의 LOT는 결과에 나오지 않는다.
    List<InventoryLot> findAllByIdInAndProductOrganizationId(
            Collection<Long> ids,
            Long organizationId
    );
}
