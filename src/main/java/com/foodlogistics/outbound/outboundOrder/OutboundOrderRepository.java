package com.foodlogistics.outbound.outboundOrder;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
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

    // 우리 조직의 상태별 건수
    @Query("""
            select new com.foodlogistics.outbound.outboundOrder.OutboundStatusCount(o.status, count(o))
            from OutboundOrder o
            where o.organization.id = :organizationId
            group by o.status
            """)
    List<OutboundStatusCount> countByStatus(@Param("organizationId") Long organizationId);

    // 오늘 출고 예정 건수
    @Query("""
            select count(o) from OutboundOrder o
            where o.organization.id = :organizationId
            and o.requestedDate >= :from
            and o.requestedDate < :to
            and o.status in :statuses
            """)
    long countScheduled(@Param("organizationId") Long organizationId,
                        @Param("from") LocalDateTime from,
                        @Param("to") LocalDateTime to,
                        @Param("statuses") Collection<OutboundStatus> statuses);

    // 우선순위별 대기 건수
    @Query("""
            select count(o) from OutboundOrder o
            where o.organization.id = :organizationId
            and o.priority = :priority
            and o.status in :statuses
            """)
    long countByPriorityAndStatusIn(@Param("organizationId") Long organizationId,
                                    @Param("priority") OutboundPriority priority,
                                    @Param("statuses") Collection<OutboundStatus> statuses);
}
