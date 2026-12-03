package com.foodlogistics.outbound.outboundOrder;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface OutboundOrderRepository extends JpaRepository<OutboundOrder, Long> {

    // #11 반품 접수: 같은 조직의 원출고를 라인까지 조회
    @Query("""
            select distinct o from OutboundOrder o
            left join fetch o.lines
            where o.id = :id and o.organizationId = :organizationId
            """)
    Optional<OutboundOrder> findDetail(@Param("id") Long id,
                                       @Param("organizationId") Long organizationId);
}
