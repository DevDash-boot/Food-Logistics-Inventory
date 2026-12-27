package com.foodlogistics.inventory.domain.inventoryMovement;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface InventoryMovementRepository extends JpaRepository<InventoryMovement, Long> {

    // 이동 시작, 완료, 취소 시 동일 이동 작업의 동시 변경 방지
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<InventoryMovement> findForUpdateByIdAndInventoryLotProductOrganizationId(
            Long id,
            Long organizationId
    );

    // 조직별 재고 이동 이력 조회 및 조건별 검색
    @EntityGraph(attributePaths = {
            "inventoryLot",
            "inventoryLot.product",
            "fromLocation",
            "fromLocation.warehouse",
            "toLocation",
            "toLocation.warehouse",
            "requestedBy",
            "startedBy",
            "completedBy",
            "cancelledBy"
    })
    @Query("""
        SELECT m
        FROM InventoryMovement m
        JOIN m.inventoryLot l
        JOIN l.product p
        JOIN m.fromLocation f
        JOIN m.toLocation t
        JOIN m.requestedBy requester
        LEFT JOIN m.startedBy starter
        LEFT JOIN m.completedBy completer
        LEFT JOIN m.cancelledBy canceller
        WHERE p.organization.id = :organizationId
          AND f.warehouse.organization.id = :organizationId
          AND t.warehouse.organization.id = :organizationId
          AND requester.organization.id = :organizationId
          AND (starter.id IS NULL OR starter.organization.id = :organizationId)
          AND (completer.id IS NULL OR completer.organization.id = :organizationId)
          AND (canceller.id IS NULL OR canceller.organization.id = :organizationId)
          AND (:requestedFrom IS NULL OR m.requestedAt >= :requestedFrom)
          AND (:requestedTo IS NULL OR m.requestedAt < :requestedTo)
          AND (:productId IS NULL OR p.id = :productId)
          AND (:lotNumber IS NULL OR l.lotNumber = :lotNumber)
          AND (:status IS NULL OR m.status = :status)
          AND (:userId IS NULL
               OR requester.id = :userId
               OR starter.id = :userId
               OR completer.id = :userId
               OR canceller.id = :userId)
        ORDER BY m.requestedAt DESC, m.id DESC
        """)
    Page<InventoryMovement> searchMovements(
            @Param("organizationId") Long organizationId,
            @Param("requestedFrom") LocalDateTime requestedFrom,
            @Param("requestedTo") LocalDateTime requestedTo,
            @Param("productId") Long productId,
            @Param("lotNumber") String lotNumber,
            @Param("status") InventoryMovementStatus status,
            @Param("userId") Long userId,
            Pageable pageable
    );

}
