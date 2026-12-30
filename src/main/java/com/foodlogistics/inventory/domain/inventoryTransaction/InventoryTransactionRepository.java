package com.foodlogistics.inventory.domain.inventoryTransaction;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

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

    // 해당 반품이 한 재고에 남긴 격리 수량
    @Query("""
        SELECT COALESCE(SUM(t.quarantinedDelta), 0)
        FROM InventoryTransaction t
        WHERE t.referenceType = 'RETURN_ORDER'
          AND t.referenceId = :returnOrderId
          AND t.inventoryBalance.id = :balanceId
        """)
    long sumReturnQuarantinedAt(
            @Param("returnOrderId") Long returnOrderId,
            @Param("balanceId") Long balanceId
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

    // 실제 출고된 상품별 수량을 조회한다.
    @Query("""
        SELECT t.inventoryBalance.inventoryLot.product.id AS productId,
               -SUM(t.allocatedDelta) AS shippedQuantity
        FROM InventoryTransaction t
        WHERE t.referenceType = 'OUTBOUND_ORDER'
          AND t.referenceId = :outboundOrderId
          AND t.type = :type
          AND t.inventoryBalance.inventoryLot.product.organization.id = :organizationId
        GROUP BY t.inventoryBalance.inventoryLot.product.id
        """)
    List<ShippedProductQuantity> findShippedQuantitiesByProduct(
            @Param("organizationId") Long organizationId,
            @Param("outboundOrderId") Long outboundOrderId,
            @Param("type") InventoryTransactionType type
    );

    interface ShippedProductQuantity {
        Long getProductId();
        Long getShippedQuantity();
    }

    // 원출고에서 해당 LOT로 실제 출고한 수량
    @Query("""
        SELECT COALESCE(-SUM(t.allocatedDelta), 0)
        FROM InventoryTransaction t
        WHERE t.referenceType = 'OUTBOUND_ORDER'
          AND t.referenceId = :outboundOrderId
          AND t.type = :type
          AND t.inventoryBalance.inventoryLot.id = :lotId
          AND t.inventoryBalance.inventoryLot.product.organization.id = :organizationId
        """)
    long sumShippedQuantityByLot(
            @Param("organizationId") Long organizationId,
            @Param("outboundOrderId") Long outboundOrderId,
            @Param("lotId") Long lotId,
            @Param("type") InventoryTransactionType type
    );

    // 같은 원출고의 해당 LOT에서 이미 재입고·격리한 수량
    @Query("""
        SELECT COALESCE(SUM(t.availableDelta + t.quarantinedDelta), 0)
        FROM InventoryTransaction t
        WHERE t.referenceType = 'RETURN_ORDER'
          AND t.type IN :types
          AND t.inventoryBalance.inventoryLot.id = :lotId
          AND t.referenceId IN (
              SELECT r.id
              FROM ReturnOrder r
              WHERE r.outboundOrder.id = :outboundOrderId
                AND r.organization.id = :organizationId
          )
        """)
    long sumProcessedReturnQuantityByLot(
            @Param("organizationId") Long organizationId,
            @Param("outboundOrderId") Long outboundOrderId,
            @Param("lotId") Long lotId,
            @Param("types") java.util.Collection<InventoryTransactionType> types
    );

}
