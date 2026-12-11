package com.foodlogistics.outbound.outboundOrder;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface OutboundOrderRepository extends JpaRepository<OutboundOrder, Long> {

    // #11 반품 접수: 같은 조직의 원출고를 라인까지 조회
    @Query("""
            select distinct o from OutboundOrder o
            left join fetch o.lines
            left join fetch o.customer
            where o.id = :id and o.organization.id = :organizationId
            """)
    Optional<OutboundOrder> findDetail(@Param("id") Long id,
                                       @Param("organizationId") Long organizationId);

    // 할당/해제용 조회 + 비관적 쓰기 락
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select o from OutboundOrder o
            where o.id = :id and o.organization.id = :organizationId
            """)
    Optional<OutboundOrder> findForUpdate(@Param("id") Long id,
                                          @Param("organizationId") Long organizationId);

    // 출고 요청 목록
    @Query(value = """
            select o from OutboundOrder o
            join fetch o.customer
            where o.organization.id = :organizationId
            and (:status is null or o.status = :status)
            and (:from is null or o.requestedDate >= :from)
            and (:toExclusive is null or o.requestedDate < :toExclusive)
            """,
            countQuery = """
            select count(o) from OutboundOrder o
            where o.organization.id = :organizationId
            and (:status is null or o.status = :status)
            and (:from is null or o.requestedDate >= :from)
            and (:toExclusive is null or o.requestedDate < :toExclusive)
            """)
    Page<OutboundOrder> search(@Param("organizationId") Long organizationId,
                               @Param("status") OutboundStatus status,
                               @Param("from") LocalDateTime from,
                               @Param("toExclusive") LocalDateTime toExclusive,
                               Pageable pageable);
}
