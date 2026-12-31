package com.foodlogistics.returnquality.disposal;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface InventoryDisposalRequestRepository
        extends JpaRepository<InventoryDisposalRequest, Long> {

    boolean existsByOrganization_IdAndRequestKey(
            Long organizationId,
            String requestKey
    );

    boolean existsByInventoryBalance_IdAndStatusIn(
            Long inventoryBalanceId,
            Collection<InventoryDisposalRequestStatus> statuses
    );

    @Query(
            value = """
                SELECT r
                FROM InventoryDisposalRequest r
                JOIN FETCH r.inventoryBalance b
                JOIN FETCH b.inventoryLot l
                JOIN FETCH l.product p
                JOIN FETCH b.storageLocation s
                JOIN FETCH s.warehouse w
                LEFT JOIN FETCH r.requestedBy
                LEFT JOIN FETCH r.decidedBy
                WHERE p.organization.id = :organizationId
                  AND w.organization.id = :organizationId
                  AND (:status IS NULL OR r.status = :status)
                """,
            countQuery = """
                SELECT COUNT(r)
                FROM InventoryDisposalRequest r
                JOIN r.inventoryBalance b
                JOIN b.inventoryLot l
                JOIN l.product p
                JOIN b.storageLocation s
                JOIN s.warehouse w
                WHERE p.organization.id = :organizationId
                  AND w.organization.id = :organizationId
                  AND (:status IS NULL OR r.status = :status)
                """
    )
    Page<InventoryDisposalRequest> findAllByOrganizationId(
            @Param("organizationId") Long organizationId,
            @Param("status") InventoryDisposalRequestStatus status,
            Pageable pageable
    );

    @Query("""
        SELECT r
        FROM InventoryDisposalRequest r
        JOIN r.inventoryBalance b
        JOIN b.inventoryLot l
        JOIN l.product p
        JOIN b.storageLocation s
        JOIN s.warehouse w
        WHERE r.id = :requestId
          AND p.organization.id = :organizationId
          AND w.organization.id = :organizationId
        """)
    Optional<InventoryDisposalRequest> findByIdAndOrganizationId(
            @Param("requestId") Long requestId,
            @Param("organizationId") Long organizationId
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT r
        FROM InventoryDisposalRequest r
        JOIN r.inventoryBalance b
        JOIN b.inventoryLot l
        JOIN l.product p
        JOIN b.storageLocation s
        JOIN s.warehouse w
        WHERE r.id = :requestId
          AND p.organization.id = :organizationId
          AND w.organization.id = :organizationId
        """)
    Optional<InventoryDisposalRequest> findForUpdateByIdAndOrganizationId(
            @Param("requestId") Long requestId,
            @Param("organizationId") Long organizationId
    );

    // 자동 요청 생성에 필요한 만료 재고 정보
    interface ExpiredBalanceCandidate {
        Long getBalanceId();
        Long getOrganizationId();
        Long getBalanceVersion();
        Integer getQuantity();
    }

    @Query("""
        SELECT b.id AS balanceId,
               p.organization.id AS organizationId,
               b.version AS balanceVersion,
               b.availableQuantity AS quantity
        FROM InventoryBalance b
        JOIN b.inventoryLot l
        JOIN l.product p
        JOIN b.storageLocation s
        JOIN s.warehouse w
        WHERE b.id > :afterId
          AND l.expirationDate < :today
          AND b.availableQuantity > 0
          AND p.organization.id = w.organization.id
          AND NOT EXISTS (
              SELECT r.id
              FROM InventoryDisposalRequest r
              WHERE r.inventoryBalance = b
                AND r.status IN :activeStatuses
          )
        ORDER BY b.id ASC
        """)
    List<ExpiredBalanceCandidate> findExpiredCandidates(
            @Param("today") LocalDate today,
            @Param("afterId") Long afterId,
            @Param("activeStatuses") Collection<InventoryDisposalRequestStatus> activeStatuses,
            Pageable pageable
    );
}