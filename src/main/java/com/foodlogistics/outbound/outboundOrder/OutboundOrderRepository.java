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

    // 같은 조직의 출고 요청인지 확인 (인수인계 연결용)
    boolean existsByIdAndOrganizationId(Long id, Long organizationId);

    // 반품 접수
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

    // 출고 요청 목록 (우선순위는 선택 조건)
    @Query(value = """
            select o from OutboundOrder o
            join fetch o.customer
            where o.organization.id = :organizationId
            and (:status is null or o.status = :status)
            and (:from is null or o.requestedDate >= :from)
            and (:toExclusive is null or o.requestedDate < :toExclusive)
            and (:priority is null or o.priority = :priority)
            and (:openOnly = false or o.status not in (
                    com.foodlogistics.outbound.outboundOrder.OutboundStatus.SHIPPED,
                    com.foodlogistics.outbound.outboundOrder.OutboundStatus.CANCELLED))
            and (:pickedFrom is null or exists (
                    select pt.id from PickingTask pt
                    where pt.outboundOrder = o
                    and pt.status = com.foodlogistics.outbound.picking.PickingStatus.COMPLETED
                    and pt.completedAt >= :pickedFrom
                    and pt.completedAt < :pickedTo))
            """,
            countQuery = """
                    select count(o) from OutboundOrder o
                    where o.organization.id = :organizationId
                    and (:status is null or o.status = :status)
                    and (:from is null or o.requestedDate >= :from)
                    and (:toExclusive is null or o.requestedDate < :toExclusive)
                    and (:priority is null or o.priority = :priority)
                    and (:openOnly = false or o.status not in (
                            com.foodlogistics.outbound.outboundOrder.OutboundStatus.SHIPPED,
                            com.foodlogistics.outbound.outboundOrder.OutboundStatus.CANCELLED))
                    and (:pickedFrom is null or exists (
                            select pt.id from PickingTask pt
                            where pt.outboundOrder = o
                            and pt.status = com.foodlogistics.outbound.picking.PickingStatus.COMPLETED
                            and pt.completedAt >= :pickedFrom
                            and pt.completedAt < :pickedTo))
                    """)
    Page<OutboundOrder> search(@Param("organizationId") Long organizationId,
                               @Param("status") OutboundStatus status,
                               @Param("from") LocalDateTime from,
                               @Param("toExclusive") LocalDateTime toExclusive,
                               @Param("priority") OutboundPriority priority,
                               @Param("openOnly") boolean openOnly,
                               @Param("pickedFrom") LocalDateTime pickedFrom,
                               @Param("pickedTo") LocalDateTime pickedTo,
                               Pageable pageable);

    // 출고 요청 목록을 우선순위순
    @Query(value = """
            select o from OutboundOrder o
            join fetch o.customer
            where o.organization.id = :organizationId
            and (:status is null or o.status = :status)
            and (:from is null or o.requestedDate >= :from)
            and (:toExclusive is null or o.requestedDate < :toExclusive)
            and (:priority is null or o.priority = :priority)
            and (:openOnly = false or o.status not in (
                    com.foodlogistics.outbound.outboundOrder.OutboundStatus.SHIPPED,
                    com.foodlogistics.outbound.outboundOrder.OutboundStatus.CANCELLED))
            and (:pickedFrom is null or exists (
                    select pt.id from PickingTask pt
                    where pt.outboundOrder = o
                    and pt.status = com.foodlogistics.outbound.picking.PickingStatus.COMPLETED
                    and pt.completedAt >= :pickedFrom
                    and pt.completedAt < :pickedTo))
            order by (case o.priority
                         when com.foodlogistics.outbound.outboundOrder.OutboundPriority.HIGH then 0
                         when com.foodlogistics.outbound.outboundOrder.OutboundPriority.NORMAL then 1
                         else 2 end) * :sign asc,
                     o.requestedDate asc,
                     o.id asc
            """,
            countQuery = """
                    select count(o) from OutboundOrder o
                    where o.organization.id = :organizationId
                    and (:status is null or o.status = :status)
                    and (:from is null or o.requestedDate >= :from)
                    and (:toExclusive is null or o.requestedDate < :toExclusive)
                    and (:priority is null or o.priority = :priority)
                    and (:openOnly = false or o.status not in (
                            com.foodlogistics.outbound.outboundOrder.OutboundStatus.SHIPPED,
                            com.foodlogistics.outbound.outboundOrder.OutboundStatus.CANCELLED))
                    and (:pickedFrom is null or exists (
                            select pt.id from PickingTask pt
                            where pt.outboundOrder = o
                            and pt.status = com.foodlogistics.outbound.picking.PickingStatus.COMPLETED
                            and pt.completedAt >= :pickedFrom
                            and pt.completedAt < :pickedTo))
                    """)
    Page<OutboundOrder> searchOrderedByPriority(@Param("organizationId") Long organizationId,
                                                @Param("status") OutboundStatus status,
                                                @Param("from") LocalDateTime from,
                                                @Param("toExclusive") LocalDateTime toExclusive,
                                                @Param("priority") OutboundPriority priority,
                                                @Param("sign") int sign,
                                                @Param("openOnly") boolean openOnly,
                                                @Param("pickedFrom") LocalDateTime pickedFrom,
                                                @Param("pickedTo") LocalDateTime pickedTo,
                                                Pageable pageable);

    // 우리 조직의 상태별 건수
    @Query("""
            select new com.foodlogistics.outbound.outboundOrder.OutboundStatusCount(o.status, count(o))
            from OutboundOrder o
            where o.organization.id = :organizationId
            group by o.status
            """)
    List<OutboundStatusCount> countByStatus(@Param("organizationId") Long organizationId);

    // 납기 초과 건수
    @Query("""
            select count(o) from OutboundOrder o
            where o.organization.id = :organizationId
            and o.requestedDate < :before
            and o.status in :statuses
            """)
    long countOverdue(@Param("organizationId") Long organizationId,
                      @Param("before") LocalDateTime before,
                      @Param("statuses") Collection<OutboundStatus> statuses);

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

    // 출고 날짜·우선순위·출고일시순 일괄 할당 대상 조회
    @Query("""
            select o.id from OutboundOrder o
            where o.organization.id = :organizationId
            and o.status in :statuses
            and o.id in :ids
            order by cast(o.requestedDate as LocalDate) asc,
                     (case o.priority
                         when com.foodlogistics.outbound.outboundOrder.OutboundPriority.HIGH then 0
                         when com.foodlogistics.outbound.outboundOrder.OutboundPriority.NORMAL then 1
                         else 2 end) asc,
                     o.requestedDate asc,
                     o.id asc
            """)
    List<Long> findAllocatableIdsOrdered(@Param("organizationId") Long organizationId,
                                         @Param("statuses") Collection<OutboundStatus> statuses,
                                         @Param("ids") Collection<Long> ids);
}
