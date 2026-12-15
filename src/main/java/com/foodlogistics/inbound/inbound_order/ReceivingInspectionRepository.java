package com.foodlogistics.inbound.inbound_order;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ReceivingInspectionRepository extends JpaRepository<ReceivingInspection , Long> {
    // 합격 , 부분합격 조회
    @Query("""
    select r from ReceivingInspection r join fetch r.inboundLine l join fetch l.product p
    where l.inboundOrder.id = :inboundOrderId and r.passQuantity > 0
""")
    List<ReceivingInspection> findAllPassedInspections(@Param("inboundOrderId") Long inboundOrderId);

    // 불합격 , 부분합격 조회
    @Query("""
    select r from ReceivingInspection r join fetch r.inboundLine l join fetch l.product p
    where l.inboundOrder.id = :inboundOrderId and r.failQuantity > 0
""")
    List<ReceivingInspection> findAllFailedInspections(@Param("inboundOrderId") Long inboundOrderId);
}
