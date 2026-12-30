package com.foodlogistics.outbound.picking;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface PickingRepository extends JpaRepository<PickingTask, Long> {

    // 출고 요청의 피킹 작업 조회 (요청 1건당 작업 1건)
    Optional<PickingTask> findByOutboundOrderId(Long outboundOrderId);

    // 담당자 후보 조회
    @Query("""
            select distinct new com.foodlogistics.outbound.picking.PickingRes$AssigneeDto(ur.user.id, ur.user.name)
            from UserRole ur
            where ur.user.organization.id = :organizationId
              and ur.user.status = com.foodlogistics.account.user.UserStatus.ACTIVE
              and ur.role.roleCode in (com.foodlogistics.account.user.RoleCode.OUTBOUND_STAFF,
                                       com.foodlogistics.account.user.RoleCode.ORG_ADMIN)
            order by ur.user.name, ur.user.id
            """)
    List<PickingRes.AssigneeDto> findAssignees(@Param("organizationId") Long organizationId);

    // 작업자 생산성 집계용 한 행
    record ProductivityRow(Long assigneeId, String assigneeName, LocalDateTime startedAt,
                           LocalDateTime completedAt, long lineCount, long shortLineCount) {}

    // 완료된 작업을 완료 시각 기간으로 조회
    @Query("""
            select new com.foodlogistics.outbound.picking.PickingRepository$ProductivityRow(
                pt.assignee.id, pt.assignee.name, pt.startedAt, pt.completedAt,
                (select count(l) from PickingLine l where l.pickingTask = pt),
                (select count(l) from PickingLine l
                    where l.pickingTask = pt and l.quantity < l.allocation.quantity))
            from PickingTask pt
            where pt.outboundOrder.organization.id = :organizationId
            and pt.status = com.foodlogistics.outbound.picking.PickingStatus.COMPLETED
            and pt.assignee is not null
            and pt.startedAt is not null
            and pt.completedAt is not null
            and (:from is null or pt.completedAt >= :from)
            and (:toExclusive is null or pt.completedAt < :toExclusive)
            """)
    List<ProductivityRow> findProductivityRows(@Param("organizationId") Long organizationId,
                                               @Param("from") LocalDateTime from,
                                               @Param("toExclusive") LocalDateTime toExclusive);

    // 작업 번호순 또는 출고 날짜·우선순위·출고일시·등록순 목록 검색
    @Query("""
            select pt from PickingTask pt
            where pt.outboundOrder.organization.id = :organizationId
            and (:status is null or pt.status = :status)
            and (:outboundOrderId is null or pt.outboundOrder.id = :outboundOrderId)
            and (:priority is null or pt.outboundOrder.priority = :priority)
            order by case when :byNumber = true then pt.id end asc,
                     cast(pt.outboundOrder.requestedDate as LocalDate) asc,
                     case pt.outboundOrder.priority
                         when com.foodlogistics.outbound.outboundOrder.OutboundPriority.HIGH then 0
                         when com.foodlogistics.outbound.outboundOrder.OutboundPriority.NORMAL then 1
                         else 2 end asc,
                     pt.outboundOrder.requestedDate asc,
                     pt.outboundOrder.id asc,
                     pt.id asc
            """)
    Page<PickingTask> search(@Param("organizationId") Long organizationId,
                             @Param("status") PickingStatus status,
                             @Param("outboundOrderId") Long outboundOrderId,
                             @Param("priority") com.foodlogistics.outbound.outboundOrder.OutboundPriority priority,
                             @Param("byNumber") boolean byNumber,
                             Pageable pageable);

    // 출고일 순 기본 검색
    default Page<PickingTask> search(Long organizationId, PickingStatus status, Long outboundOrderId,
                                     com.foodlogistics.outbound.outboundOrder.OutboundPriority priority,
                                     Pageable pageable) {
        return search(organizationId, status, outboundOrderId, priority, false, pageable);
    }

    // 소요 시간 비교용
    record DurationRow(Long taskId, Long outboundOrderId, Long assigneeId, String assigneeName,
                       LocalDateTime startedAt, LocalDateTime completedAt) {}

    // 완료된 작업을 완료 시각 기간으로 조회
    @Query("""
            select new com.foodlogistics.outbound.picking.PickingRepository$DurationRow(
                pt.id, pt.outboundOrder.id, pt.assignee.id, pt.assignee.name, pt.startedAt, pt.completedAt)
            from PickingTask pt
            where pt.outboundOrder.organization.id = :organizationId
            and pt.status = com.foodlogistics.outbound.picking.PickingStatus.COMPLETED
            and pt.assignee is not null
            and pt.startedAt is not null
            and pt.completedAt is not null
            and pt.completedAt >= :from
            and pt.completedAt < :toExclusive
            """)
    List<DurationRow> findDurationRows(@Param("organizationId") Long organizationId,
                                       @Param("from") LocalDateTime from,
                                       @Param("toExclusive") LocalDateTime toExclusive);

    // 오래 방치된 진행 중 작업
    @Query("""
            select pt from PickingTask pt
            join fetch pt.assignee
            where pt.outboundOrder.organization.id = :organizationId
            and pt.status = com.foodlogistics.outbound.picking.PickingStatus.IN_PROGRESS
            and pt.startedAt is not null
            and pt.startedAt < :startedBefore
            order by pt.startedAt asc, pt.id asc
            """)
    List<PickingTask> findStalled(@Param("organizationId") Long organizationId,
                                  @Param("startedBefore") LocalDateTime startedBefore);

    // 부족 사유 집계용 한 줄
    record ShortReasonRow(String reason, long lineCount, long shortQuantity) {}

    // 부족 사유별 집계
    @Query("""
            select new com.foodlogistics.outbound.picking.PickingRepository$ShortReasonRow(
                l.shortReason, count(l), sum(l.allocation.quantity - l.quantity))
            from PickingLine l
            where l.pickingTask.outboundOrder.organization.id = :organizationId
            and l.pickingTask.status = com.foodlogistics.outbound.picking.PickingStatus.COMPLETED
            and l.shortReason is not null
            and l.quantity < l.allocation.quantity
            and (:from is null or l.pickingTask.completedAt >= :from)
            and (:toExclusive is null or l.pickingTask.completedAt < :toExclusive)
            group by l.shortReason
            order by count(l) desc, l.shortReason asc
            """)
    List<ShortReasonRow> findShortReasonRows(@Param("organizationId") Long organizationId,
                                             @Param("from") LocalDateTime from,
                                             @Param("toExclusive") LocalDateTime toExclusive);

    // 덜 담은 재고 한 줄
    record ShortStockRow(Long inventoryBalanceId, String productName, String lotNumber, String warehouseName,
                         String locationCode, int availableQuantity, int shortQuantity, String reason,
                         LocalDateTime pickedAt) {}

    // 덜 담은 뒤 아직 실사하지 않은 재고. 피킹 완료 뒤에 시작해 끝난 실사가 있으면 확인한 것으로 본다.
    @Query("""
            select new com.foodlogistics.outbound.picking.PickingRepository$ShortStockRow(
                b.id, p.name, lot.lotNumber, w.name, s.code, b.availableQuantity,
                a.quantity - l.quantity, l.shortReason, pt.completedAt)
            from PickingLine l
            join l.pickingTask pt
            join l.allocation a
            join a.inventoryBalance b
            join b.inventoryLot lot
            join lot.product p
            join b.storageLocation s
            join s.warehouse w
            where pt.outboundOrder.organization.id = :organizationId
            and pt.status = com.foodlogistics.outbound.picking.PickingStatus.COMPLETED
            and l.quantity < a.quantity
            and (b.availableQuantity > 0 or b.allocatedQuantity > 0)
            and not exists (
                select sl.id from StocktakeLine sl
                where sl.inventoryBalance = b
                and sl.stocktake.startedAt >= pt.completedAt
                and sl.stocktake.status in (
                    com.foodlogistics.inventory.domain.stocktake.StocktakeStatus.COMPLETED,
                    com.foodlogistics.inventory.domain.stocktake.StocktakeStatus.ADJUSTED,
                    com.foodlogistics.inventory.domain.stocktake.StocktakeStatus.CLOSED))
            order by pt.completedAt desc, l.id desc
            """)
    List<ShortStockRow> findUncheckedShortStocks(@Param("organizationId") Long organizationId);

    // 출고 요청 ID만 조회
    @Query("""
            select pt.outboundOrder.id from PickingTask pt
            where pt.id = :id
            and pt.outboundOrder.organization.id = :organizationId
            """)
    Optional<Long> findOutboundOrderId(@Param("id") Long id, @Param("organizationId") Long organizationId);

    // 작업 잠금 조회
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select pt from PickingTask pt
            where pt.id = :id
            and pt.outboundOrder.organization.id = :organizationId
            """)
    Optional<PickingTask> findForUpdate(@Param("id") Long id, @Param("organizationId") Long organizationId);

    // 기간 안에 완료한 피킹 작업 수
    @Query("""
            select count(pt) from PickingTask pt
            where pt.outboundOrder.organization.id = :organizationId
            and pt.status = com.foodlogistics.outbound.picking.PickingStatus.COMPLETED
            and pt.completedAt >= :from
            and pt.completedAt < :toExclusive
            """)
    long countCompleted(@Param("organizationId") Long organizationId,
                        @Param("from") LocalDateTime from,
                        @Param("toExclusive") LocalDateTime toExclusive);

    // 묶음에 속한 작업 ID
    @Query("""
            select pt.id from PickingTask pt
            where pt.wave.id = :waveId
            and pt.outboundOrder.organization.id = :organizationId
            order by pt.id
            """)
    List<Long> findIdsByWaveId(@Param("waveId") Long waveId, @Param("organizationId") Long organizationId);

    // 출고 확정 실적 한 행
    record ShippedRow(Long outboundOrderId, LocalDateTime shippedAt, Long customerId,
                      String customerName, long quantity) {}

    // 기간 안에 확정한 요청별 실출고 수량
    @Query("""
            select new com.foodlogistics.outbound.picking.PickingRepository$ShippedRow(
                o.id, o.shippedAt, o.customer.id, o.customer.name, sum(l.quantity))
            from PickingLine l join l.pickingTask.outboundOrder o
            where o.organization.id = :organizationId
            and o.status = com.foodlogistics.outbound.outboundOrder.OutboundStatus.SHIPPED
            and o.shippedAt >= :from and o.shippedAt < :toExclusive
            group by o.id, o.shippedAt, o.customer.id, o.customer.name
            """)
    List<ShippedRow> findShippedRows(@Param("organizationId") Long organizationId,
                                       @Param("from") LocalDateTime from,
                                       @Param("toExclusive") LocalDateTime toExclusive);
}
