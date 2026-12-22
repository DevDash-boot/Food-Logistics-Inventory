package com.foodlogistics.returnquality.returnorder;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.data.domain.Pageable;
import java.util.Optional;

public interface ReturnOrderRepository extends JpaRepository<ReturnOrder, Long> {

    @Query
            (
                    value = """
                            SELECT r FROM ReturnOrder r 
                            WHERE r.organization.id = :organizationId
                            AND (:status is null or r.status = :status)               
                            AND (:outboundOrderId is null or r.outboundOrder.id = :outboundOrderId)
                            """,

                    countQuery = """
                            SELECT count(r) FROM ReturnOrder r
                            WHERE r.organization.id = :organizationId
                            AND (:status is null or r.status = :status)
                            AND (:outboundOrderId is null or r.outboundOrder.id = :outboundOrderId)
                            """
            )
    Page<ReturnOrder> search(
            @Param("organizationId") Long organizationId,
            @Param("status") ReturnOrderStatus status,
            @Param("outboundOrderId") Long outboundOrderId,
            Pageable pageable
    );

    @Query("""
            SELECT DISTINCT r FROM ReturnOrder r
            LEFT JOIN FETCH r.lines
            WHERE r.id = :id AND r.organization.id = :organizationId
            """)
    Optional<ReturnOrder> findDetail(
            @Param("id") Long id,
            @Param("organizationId") Long organizationId
    );

    @Query("""
        select coalesce(sum(l.quantity), 0)
        from ReturnLine l
        where l.returnOrder.organization.id = :organizationId
          and l.returnOrder.outboundOrder.id = :outboundOrderId
          and l.productId = :productId
          and not exists (
              select i.id
              from ReturnInspection i
              where i.returnOrder = l.returnOrder
                and i.result = :rejectedResult
          )
        """)
    long sumPreviouslyReturnedQuantity(
            @Param("organizationId") Long organizationId,
            @Param("outboundOrderId") Long outboundOrderId,
            @Param("productId") Long productId,
            @Param("rejectedResult") InspectionResult rejectedResult
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
        SELECT DISTINCT r FROM ReturnOrder r
        LEFT JOIN FETCH r.lines
        WHERE r.id = :id AND r.organization.id = :organizationId
        """)
    Optional<ReturnOrder> findDetailForUpdate(
            @Param("id") Long id,
            @Param("organizationId") Long organizationId
    );
}
