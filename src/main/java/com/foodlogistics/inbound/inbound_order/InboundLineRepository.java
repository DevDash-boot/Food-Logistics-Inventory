package com.foodlogistics.inbound.inbound_order;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface InboundLineRepository extends JpaRepository<InboundLine , Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
       select l from InboundLine l join fetch l.product p
       where l.inboundOrder.id = :inboundOrderId
""")
    List<InboundLine> findWithLockByIdWithProducts(@Param("inboundOrderId") Long inboundOrderId);

    // 입고 상세조회에 필요한 항목
    // DTO projection 사용해 DB에서 바로 DTO로 가져옴.
    @Query( """
       select new com.foodlogistics.inbound.inbound_order.InboundOrderRes$InboundLineDetailRes (
            l.id , p.id , p.name , l.expectedQuantity , l.receivedQuantity , l.missingReason , r.receivedQuantity ,
            r.id , u.id , u.name , r.passQuantity , r.failQuantity ,
            r.result , r.temperature , r.manufactureDate , r.expirationDate , r.reason , lot.id , lot.lotNumber      
       )
       from InboundLine l join l.product p left join ReceivingInspection r  on r.inboundLine = l
       left join r.inspector u left join r.inventoryLot lot
       where l.inboundOrder.id = :orderId
       order by l.id
""" )
    List<InboundOrderRes.InboundLineDetailRes> findLineDetails(@Param("orderId") Long orderId);

    // 메서드명 기반 쿼리.
    boolean existsByProduct_IdAndInboundOrder_Organization_IdAndInboundOrder_StatusIn(
            Long productId , Long organizationId , List<InboundStatus> statuses
    );

}
