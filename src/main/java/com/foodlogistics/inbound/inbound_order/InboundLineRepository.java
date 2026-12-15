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
    List<InboundLine> LockFindByIdWithProducts(@Param("inboundOrderId") Long inboundOrderId);
}
