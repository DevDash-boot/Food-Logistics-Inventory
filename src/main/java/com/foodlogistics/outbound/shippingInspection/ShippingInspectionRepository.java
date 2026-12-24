package com.foodlogistics.outbound.shippingInspection;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ShippingInspectionRepository extends JpaRepository<ShippingInspection, Long> {

    // 불합격 사유 집계용 한 줄
    record FailReasonRow(String reason, long count) {}

    // 불합격 사유별 집계
    @Query("""
            select new com.foodlogistics.outbound.shippingInspection.ShippingInspectionRepository$FailReasonRow(
                trim(i.reason), count(i))
            from ShippingInspection i
            where i.outboundOrder.organization.id = :organizationId
            and i.result = com.foodlogistics.outbound.shippingInspection.ShippingInspectionResult.FAILED
            and (:from is null or i.inspectedAt >= :from)
            and (:toExclusive is null or i.inspectedAt < :toExclusive)
            group by trim(i.reason)
            order by count(i) desc, trim(i.reason) asc
            """)
    List<FailReasonRow> findFailReasonRows(@Param("organizationId") Long organizationId,
                                           @Param("from") LocalDateTime from,
                                           @Param("toExclusive") LocalDateTime toExclusive);

    // 출고 요청의 최신 검수 조회
    Optional<ShippingInspection> findTopByOutboundOrderIdOrderByIdDesc(Long outboundOrderId);
}
