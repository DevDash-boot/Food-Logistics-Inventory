package com.foodlogistics.returnquality.qualityHold;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface QualityHoldRepository extends JpaRepository<QualityHold , Long> {

    boolean existsByInboundOrder_IdAndInventoryLot_Id(Long orderId , Long lotId);

    @Query("""
       select coalesce(sum (q.quantity), 0)
       from QualityHold q
       where q.returnOrder.id = :returnOrderId
        and q.inventoryLot.product.id = :productId
""")
    long sumReturnQuarantinedQuantityByProduct(
            @Param("returnOrderId") Long returnOrderId,
            @Param("productId") Long productId
    );

    @Query("""
       select coalesce(sum (q.quantity), 0)
       from QualityHold q
       where q.returnOrder.id = :returnOrderId
""")
    long sumReturnQuarantinedQuantity(
            @Param("returnOrderId") Long returnOrderId
    );


    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
       select q from QualityHold q
       where q.id = :id and q.inboundOrder.id = :orderId and q.inboundOrder.organization.id = :orgId
""")
    Optional<QualityHold> findWithLockIdAndOrderIdAndOrgId(@Param("id") Long id ,
                                                           @Param("orderId") Long orderId , @Param("orgId") Long orgId);


    @Query(value = """
        select new com.foodlogistics.returnquality.qualityHold.QualityHoldRes$HoldListRes(
        q.id , o.id , l.lotNumber , q.reason , p.name , s.name , u.name , q.quantity , q.remainingQuantity , q.createdAt
        )
        from QualityHold q
        join q.inboundOrder o join q.inventoryLot l join l.product p join o.supplier s left join q.processor u
        where o.organization.id = :orgId and q.sourceType = :type and q.status = :status
        and q.remainingQuantity > 0
""" , countQuery = """
            select count(q.id) from QualityHold q  join q.inboundOrder o
            where o.organization.id = :orgId and q.sourceType = :type and q.status = :status
            and q.remainingQuantity > 0
            """)
    Page<QualityHoldRes.HoldListRes> findHoldList(@Param("orgId") Long orgId ,
                                                  @Param("type") QualityHoldSourceType type ,
                                                  @Param("status") QualityHoldStatus status , Pageable pageable);

    // 메서드명 기반 쿼리.
    boolean existsByInventoryLot_Product_IdAndInventoryLot_Product_Organization_IdAndStatusAndRemainingQuantityGreaterThan(
            Long productId , Long organizationId , QualityHoldStatus status , int remainingQuantity
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
       select q from QualityHold q
       where q.returnOrder.id = :returnOrderId and q.inventoryLot.id = :lotId
         and q.status = com.foodlogistics.returnquality.qualityHold.QualityHoldStatus.HELD
       order by q.id
""")
    java.util.List<QualityHold> findHeldForUpdate(
            @org.springframework.data.repository.query.Param("returnOrderId") Long returnOrderId,
            @org.springframework.data.repository.query.Param("lotId") Long lotId);
}
