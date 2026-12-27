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

    @Query("""
        SELECT COALESCE(SUM(t.availableDelta), 0)
        FROM InventoryTransaction t
        WHERE t.referenceType = 'RETURN_ORDER'
          AND t.referenceId = :returnOrderId
          AND t.type = :type
        """)
    long sumReturnRestockedQuantity(
            @Param("returnOrderId") Long returnOrderId,
            @Param("type") InventoryTransactionType type
    );

    @Query("""
        SELECT COALESCE(SUM(t.availableDelta), 0)
        FROM InventoryTransaction t
        WHERE t.referenceType = 'RETURN_ORDER'
          AND t.referenceId = :returnOrderId
          AND t.type = :type
          AND t.inventoryBalance.inventoryLot.product.id = :productId
        """)
    long sumReturnRestockedQuantityByProduct(
            @Param("returnOrderId") Long returnOrderId,
            @Param("productId") Long productId,
            @Param("type") InventoryTransactionType type
    );

}
