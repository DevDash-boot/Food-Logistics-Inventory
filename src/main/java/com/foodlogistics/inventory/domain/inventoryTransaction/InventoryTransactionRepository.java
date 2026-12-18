package com.foodlogistics.inventory.domain.inventoryTransaction;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InventoryTransactionRepository extends JpaRepository<InventoryTransaction, Long> {

    @Query(value = """
                SELECT t
                FROM InventoryTransaction t
                JOIN FETCH t.inventoryBalance b
                JOIN FETCH b.inventoryLot l
                JOIN FETCH l.product p
                JOIN FETCH b.storageLocation s
                JOIN FETCH s.warehouse w
                JOIN FETCH t.createdBy u
                WHERE p.organization.id = :organizationId
                AND w.organization.id = :organizationId
                AND u.organization.id = :organizationId
            """,
            countQuery = """
                    SELECT COUNT(t)
                    FROM InventoryTransaction t
                    WHERE t.inventoryBalance.inventoryLot.product.organization.id = :organizationId
                    AND t.inventoryBalance.storageLocation.warehouse.organization.id = :organizationId
                    AND t.createdBy.organization.id = :organizationId
                    """)
    Page<InventoryTransaction> findByOrganizationId(
            @Param("organizationId") Long organizationId,
            Pageable pageable
    );


}
