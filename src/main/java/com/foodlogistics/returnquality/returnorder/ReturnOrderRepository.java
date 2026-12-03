package com.foodlogistics.returnquality.returnorder;

import org.springframework.data.domain.Page;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import org.springframework.data.domain.Pageable;
import java.util.Optional;

public interface ReturnOrderRepository extends JpaRepository<ReturnOrder, Long> {

    @Query
            (
                    value = """
                            SELECT r FROM ReturnOrder r 
                            WHERE r.organizationId = :organizationId
                            AND (:status is null or r.status = :status)               
                            AND (:outboundOrderId is null or r.outboundOrderId = :outboundOrderId)
                            """,

                    countQuery = """
                            SELECT count(r) FROM ReturnOrder r
                            WHERE r.organizationId = :organizationId
                            AND (:status is null or r.status = :status)
                            AND (:outboundOrderId is null or r.outboundOrderId = :outboundOrderId)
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
            WHERE r.id = :id AND r.organizationId = :organizationId
            """)
    Optional<ReturnOrder> findDetail(
            @Param("id") Long id,
            @Param("organizationId") Long organizationId
    );
}
