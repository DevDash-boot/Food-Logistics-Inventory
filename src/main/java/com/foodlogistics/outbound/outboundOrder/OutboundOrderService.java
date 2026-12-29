package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.common.audit.AuditLogRepository;
import com.foodlogistics.outbound.outboundSetting.OutboundSettingService;
import com.foodlogistics.outbound.picking.PickingTask;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.outbound.allocation.AllocationRepository;
import com.foodlogistics.outbound.allocation.AllocationStatus;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerService;
import com.foodlogistics.outbound.picking.PickingRepository;
import com.foodlogistics.outbound.shippingInspection.ShippingInspection;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionRepository;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OutboundOrderService {
    private final OutboundOrderRepository outboundOrderRepository;
    private final OrganizationRepository organizationRepository;
    private final ShippableStockPort shippableStockPort;
    private final Clock outboundClock;
    private final CustomerService customerService;
    private final AllocationRepository allocationRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final ProductRepository productRepository;
    private final PickingRepository pickingRepository;
    private final AuditLogRepository auditLogRepository;
    private final OutboundSettingService outboundSettingService;
    private final ShippingInspectionRepository shippingInspectionRepository;
    private static final int SOON_DAYS = 3;   // 납기 임박 기준 일수
    private static final int MAX_PERFORMANCE_DAYS = 92;   // 실적 조회 최대 일수

    // 출고 요청 등록
    @Transactional
    public OutboundOrderRes.OrderDto create(Long organizationId, Long userId, OutboundOrderReq.CreateDto req) {
        Organization organization = organizationId == null ? null : findOrganization(organizationId);
        Customer customer = customerService.getActiveCustomer(organizationId, req.customerId());
        OutboundOrder order = OutboundOrder.create(organization, customer, req.requestedDate());
        if (req.priority() != null) {
            order.changePriority(req.priority());
        }
        validateRequestedDate(organizationId, req.requestedDate());
        for (OutboundOrderReq.LineDto lineDto : req.lines()) {
            order.addLine(findProduct(organizationId, lineDto.productId()), lineDto.requestedQuantity());
        }
        order.markSameDayTarget(isToday(order.getRequestedDate()));
        order.applyStockCheck(hasEnoughStock(organizationId, order));
        OutboundOrder saved = outboundOrderRepository.save(order);
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "OUTBOUND_REQUESTED",
                "OutboundOrder",
                saved.getId(),
                "출고 요청 생성, 상태 " + saved.getStatus()
        ));

        return new OutboundOrderRes.OrderDto(saved);
    }

    // 출고 요청 상세
    public OutboundOrderRes.OrderDto detail(Long organizationId, Long id) {
        OutboundOrder order = findOrder(organizationId, id);
        // 화면의 검수 버튼 표시용 최신 결과
        ShippingInspectionResult inspectionResult = shippingInspectionRepository
                .findTopByOutboundOrderIdOrderByIdDesc(order.getId())
                .map(ShippingInspection::getResult)
                .orElse(null);
        return new OutboundOrderRes.OrderDto(order, getAvailableQuantities(organizationId, order), inspectionResult);
    }

    // 출고 현황 요약 (상태별 건수, 오늘 출고 예정 건수, 긴급 대기 건수, 오늘 완료한 피킹 건수, 납기 초과 건수)
    public OutboundOrderRes.SummaryDto summary(Long organizationId) {
        Map<OutboundStatus, Long> statusCounts = new EnumMap<>(OutboundStatus.class);
        for (OutboundStatus status : OutboundStatus.values()) {
            statusCounts.put(status, 0L);
        }
        for (OutboundStatusCount result : outboundOrderRepository.countByStatus(organizationId)) {
            statusCounts.put(result.status(), result.count());
        }

        LocalDateTime today = LocalDate.now(outboundClock).atStartOfDay();
        Set<OutboundStatus> openStatuses = EnumSet.complementOf(EnumSet.of(OutboundStatus.SHIPPED, OutboundStatus.CANCELLED));
        long todayScheduled = outboundOrderRepository.countScheduled(organizationId, today, today.plusDays(1),
                openStatuses);
        long urgentPending = outboundOrderRepository.countByPriorityAndStatusIn(organizationId,
                OutboundPriority.HIGH, openStatuses);
        long todayPickingCompleted = pickingRepository.countCompleted(organizationId, today, today.plusDays(1));

        long overdue = outboundOrderRepository.countOverdue(organizationId, today, openStatuses);

        return new OutboundOrderRes.SummaryDto(statusCounts, todayScheduled, urgentPending, todayPickingCompleted, overdue);
    }

    // 출고 요청 재고 확인 (조회 전용, 상태 변경 없음)
    public OutboundOrderRes.StockCheckDto stockCheck(Long organizationId, Long id) {
        OutboundOrder order = findOrder(organizationId, id);
        Map<Long, Integer> available = getAvailableQuantities(organizationId, order);
        return new OutboundOrderRes.StockCheckDto(order, available);
    }

    // 출고 요청 진행 이력 (조회 전용). 요청 자체와 피킹 작업의 감사 로그를 시각순으로 합친다.
    public List<OutboundOrderRes.HistoryDto> history(Long organizationId, Long id) {
        OutboundOrder order = findOrder(organizationId, id);
        // 피킹 작업이 없으면 어떤 작업과도 겹치지 않는 번호를 쓴다
        Long taskId = pickingRepository.findByOutboundOrderId(order.getId()).map(PickingTask::getId).orElse(-1L);
        return auditLogRepository.findByTargets(organizationId, "OutboundOrder", order.getId(), "PickingTask", taskId)
                .stream().map(OutboundOrderRes.HistoryDto::new).toList();
    }

    // 기간별 출고 실적
    public List<OutboundOrderRes.PerformanceDto> performance(Long organizationId, LocalDate from,
                                                             LocalDate to, OutboundPerformanceGroup groupBy) {
        if (from == null || to == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "조회 시작일과 종료일은 필수입니다.");
        }
        if (from.isAfter(to)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "조회 시작일은 종료일보다 늦을 수 없습니다.");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_PERFORMANCE_DAYS) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED,
                    "조회 기간은 " + MAX_PERFORMANCE_DAYS + "일 이하여야 합니다.");
        }
        List<PickingRepository.ShippedRow> shippedRows = pickingRepository.findShippedRows(
                organizationId, from.atStartOfDay(), to.plusDays(1).atStartOfDay());
        if (groupBy == OutboundPerformanceGroup.DATE) {
            Map<LocalDate, List<PickingRepository.ShippedRow>> byDate = shippedRows.stream()
                    .collect(Collectors.groupingBy(row -> row.shippedAt().toLocalDate()));
            List<OutboundOrderRes.PerformanceDto> result = new ArrayList<>();
            for (LocalDate date = from; !date.isAfter(to); date = date.plusDays(1)) {
                List<PickingRepository.ShippedRow> rows = byDate.getOrDefault(date, List.of());
                long quantity = rows.stream().mapToLong(PickingRepository.ShippedRow::quantity).sum();
                result.add(new OutboundOrderRes.PerformanceDto(date, null, null, (long) rows.size(), quantity));
            }
            return result;
        }
        // 출고처별 집계, 수량 많은 순이고 같으면 출고처 ID 순
        return shippedRows.stream()
                .collect(Collectors.groupingBy(PickingRepository.ShippedRow::customerId))
                .values().stream()
                .map(rows -> new OutboundOrderRes.PerformanceDto(null, rows.getFirst().customerId(),
                        rows.getFirst().customerName(), (long) rows.size(),
                        rows.stream().mapToLong(PickingRepository.ShippedRow::quantity).sum()))
                .sorted(Comparator.comparing(OutboundOrderRes.PerformanceDto::quantity, Comparator.reverseOrder())
                        .thenComparing(OutboundOrderRes.PerformanceDto::customerId))
                .toList();
    }

    // 출고 요청 목록
    public PageResponse<OutboundOrderRes.OrderDto> search(Long organizationId,
                                                          OutboundOrderReq.SearchDto searchDto,
                                                          Pageable pageable) {
        // 날짜 조건(LocalDate)을 하루 단위 범위로 바꾼다: from은 그날 0시부터, to는 다음 날 0시 미만
        LocalDateTime from = searchDto.from() == null ? null : searchDto.from().atStartOfDay();
        LocalDateTime toExclusive = searchDto.to() == null ? null : searchDto.to().plusDays(1).atStartOfDay();
        // 납기 조건은 날짜 범위와 겹치는 구간만 남기고 진행 중인 요청만 본다
        boolean openOnly = searchDto.dueFilter() != null || Boolean.TRUE.equals(searchDto.openOnly());
        if (searchDto.dueFilter() != null) {
            LocalDateTime todayStart = LocalDate.now(outboundClock).atStartOfDay();
            from = laterOf(from, dueFrom(searchDto.dueFilter(), todayStart));
            toExclusive = earlierOf(toExclusive, dueToExclusive(searchDto.dueFilter(), todayStart));
        }
        LocalDateTime pickedFrom = searchDto.pickedOn() == null ? null : searchDto.pickedOn().atStartOfDay();
        LocalDateTime pickedTo = pickedFrom == null ? null : pickedFrom.plusDays(1);
        Sort.Order priorityOrder = pageable.getSort().getOrderFor("priority");
        Page<OutboundOrder> pages;
        if (priorityOrder != null) {
            Pageable unsorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
            int sign = priorityOrder.isAscending() ? 1 : -1;
            pages = outboundOrderRepository.searchOrderedByPriority(organizationId, searchDto.status(),
                    from, toExclusive, searchDto.priority(), sign, openOnly,
                    pickedFrom, pickedTo, unsorted);
        } else {
            // 목록 순서 고정용 id 정렬
            Pageable ordered = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                    pageable.getSort().and(Sort.by(Sort.Direction.DESC, "id")));
            pages = outboundOrderRepository.search(organizationId, searchDto.status(),
                    from, toExclusive, searchDto.priority(), openOnly,
                    pickedFrom, pickedTo, ordered);
        }
        return PageResponse.from(pages.map(OutboundOrderRes.OrderDto::new));
    }

    // 납기 조건의 시작 시각, 제한이 없으면 null
    private LocalDateTime dueFrom(OutboundDueFilter dueFilter, LocalDateTime todayStart) {
        return switch (dueFilter) {
            case OVERDUE -> null;
            case TODAY -> todayStart;
            case SOON -> todayStart.plusDays(1);
        };
    }

    // 납기 조건의 끝 시각, 미포함
    private LocalDateTime dueToExclusive(OutboundDueFilter dueFilter, LocalDateTime todayStart) {
        return switch (dueFilter) {
            case OVERDUE -> todayStart;
            case TODAY -> todayStart.plusDays(1);
            case SOON -> todayStart.plusDays(1 + SOON_DAYS);
        };
    }

    // 두 시작 시각 중 늦은 쪽, null은 제한 없음
    private LocalDateTime laterOf(LocalDateTime a, LocalDateTime b) {
        if (a == null) {
            return b;
        }
        return b == null || a.isAfter(b) ? a : b;
    }

    // 두 끝 시각 중 이른 쪽, null은 제한 없음
    private LocalDateTime earlierOf(LocalDateTime a, LocalDateTime b) {
        if (a == null) {
            return b;
        }
        return b == null || a.isBefore(b) ? a : b;
    }

    // 우리 조직의 상품 조회
    private Product findProduct(Long organizationId, Long productId) {
        Product product = productRepository.findByIdAndOrganizationId(productId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "상품을 찾을 수 없습니다."));
        if (product.getStatus() != InventoryStatus.ACTIVE) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "거래가 중지된 상품은 출고 요청에 쓸 수 없습니다.");
        }
        return product;
    }

    // 수량 수정·취소 조회
    private OutboundOrder findOrderForModify(Long organizationId, Long id) {
        OutboundOrder order = outboundOrderRepository.findForUpdate(id, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
        if (allocationRepository.existsByOutboundOrderIdAndAllocationStatus(id, AllocationStatus.ALLOCATED)) {
            throw new ApiException(ErrorCode.INVALID_STATE, "할당이 남아 있어 수정·취소할 수 없습니다. 먼저 할당을 해제하세요.");
        }
        return order;
    }

    // 출고 요청 수량 수정
    @Transactional
    public OutboundOrderRes.OrderDto changeQuantity(Long organizationId, Long userId, Long id, Long lineId,
                                                    OutboundOrderReq.ChangeQuantityDto req) {
        OutboundOrder order = findOrderForModify(organizationId, id);
        OutboundStatus previousStatus = order.getStatus();
        Integer previousQuantity = requestedQuantityOf(order, lineId);
        order.changeLineQuantity(lineId, req.requestedQuantity());
        order.applyStockCheck(hasEnoughStock(organizationId, order));
        publishQuantityChanged(organizationId, userId, order, lineId, previousQuantity, previousStatus);
        return new OutboundOrderRes.OrderDto(order);
    }

    // 출고 요청 취소, 사유 없이 취소한다.
    @Transactional
    public OutboundOrderRes.OrderDto cancel(Long organizationId, Long userId, Long id) {
        return cancel(organizationId, userId, id, null);
    }

    // 출고 요청 취소, 사유와 메모를 저장하고 감사 로그에 남긴다.
    @Transactional
    public OutboundOrderRes.OrderDto cancel(Long organizationId, Long userId, Long id,
                                            OutboundOrderReq.CancelDto req) {
        OutboundOrder order = findOrderForModify(organizationId, id);
        OutboundStatus previousStatus = order.getStatus();
        order.cancel(req == null ? null : req.reason(), req == null ? null : req.memo());
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "OUTBOUND_CANCELLED",
                "OutboundOrder",
                order.getId(),
                fitSummary("출고 요청 상태: " + previousStatus
                        + " -> " + order.getStatus()
                        + (order.getCancelReason() == null ? "" : ", 취소 사유: " + order.getCancelReason())
                        + (order.getCancelMemo() == null ? "" : ", 메모: " + order.getCancelMemo()))
        ));
        return new OutboundOrderRes.OrderDto(order);
    }

    // 출고 요청 변경: 요청일·출고처·상품 수량·우선순위를 한 트랜잭션에서 바꾸므로 하나라도 실패하면 모두 되돌아간다
    @Transactional
    public OutboundOrderRes.OrderDto update(Long organizationId, Long userId, Long id,
                                            OutboundOrderReq.UpdateDto req) {
        OutboundOrder order = findOrderForModify(organizationId, id);
        List<OutboundOrderReq.UpdateLineDto> lines = req.lines() == null ? List.of() : req.lines();
        boolean infoChanged = req.requestedDate() != null || req.customerId() != null;
        if (!infoChanged && req.priority() == null && lines.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "변경할 값을 하나 이상 보내야 합니다.");
        }
        // 감사 로그에 남길 변경 전 값
        LocalDateTime previousDate = order.getRequestedDate();
        Customer previousCustomer = order.getCustomer();
        OutboundStatus previousStatus = order.getStatus();
        OutboundPriority previousPriority = order.getPriority();
        Map<Long, Integer> previousQuantities = new LinkedHashMap<>();

        if (infoChanged) {
            if (req.requestedDate() != null) {
                validateRequestedDate(organizationId, req.requestedDate());
            }
            Customer customer = req.customerId() == null ? null
                    : customerService.getActiveCustomer(organizationId, req.customerId());
            order.changeRequestInfo(req.requestedDate(), customer);
        }
        for (OutboundOrderReq.UpdateLineDto line : lines) {
            if (previousQuantities.containsKey(line.lineId())) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "같은 출고 라인을 두 번 보낼 수 없습니다.");
            }
            previousQuantities.put(line.lineId(), requestedQuantityOf(order, line.lineId()));
            order.changeLineQuantity(line.lineId(), line.requestedQuantity());
        }
        if (req.priority() != null) {
            order.changePriority(req.priority());
        }
        order.applyStockCheck(hasEnoughStock(organizationId, order));

        if (infoChanged) {
            eventPublisher.publishEvent(new AuditLogEvent(
                    organizationId,
                    userId,
                    "OUTBOUND_UPDATED",
                    "OutboundOrder",
                    order.getId(),
                    "요청일: " + previousDate + " -> " + order.getRequestedDate()
                            + ", 출고처: " + previousCustomer.getId() + " -> " + order.getCustomer().getId()
                            + ", 상태: " + previousStatus + " -> " + order.getStatus()
            ));
        }
        previousQuantities.forEach((lineId, previousQuantity) ->
                publishQuantityChanged(organizationId, userId, order, lineId, previousQuantity, previousStatus));
        if (req.priority() != null) {
            publishPriorityChanged(organizationId, userId, order, previousPriority);
        }
        return new OutboundOrderRes.OrderDto(order);
    }

    // 출고 우선순위 변경: 할당·피킹 중에도 바꿀 수 있으므로 할당 여부는 검사하지 않는다(취소·출고 완료만 엔터티가 거부)
    @Transactional
    public OutboundOrderRes.OrderDto changePriority(Long organizationId, Long userId, Long id,
                                                    OutboundPriority priority) {
        OutboundOrder order = outboundOrderRepository.findForUpdate(id, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
        OutboundPriority previousPriority = order.getPriority();
        order.changePriority(priority);
        publishPriorityChanged(organizationId, userId, order, previousPriority);
        return new OutboundOrderRes.OrderDto(order);
    }

    // 라인의 지금 요청 수량, 없는 라인은 null (없는 라인 검증은 changeLineQuantity가 한다)
    private Integer requestedQuantityOf(OutboundOrder order, Long lineId) {
        return order.getLines().stream()
                .filter(line -> line.getId().equals(lineId))
                .map(OutboundLine::getRequestedQuantity)
                .findFirst()
                .orElse(null);
    }

    // 요청 수량 변경 감사 로그
    private void publishQuantityChanged(Long organizationId, Long userId, OutboundOrder order, Long lineId,
                                        Integer previousQuantity, OutboundStatus previousStatus) {
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "OUTBOUND_LINE_QUANTITY_CHANGED",
                "OutboundOrder",
                order.getId(),
                "출고 라인 " + lineId
                        + " 요청 수량: " + previousQuantity
                        + " -> " + requestedQuantityOf(order, lineId)
                        + ", 상태: " + previousStatus
                        + " -> " + order.getStatus()
        ));
    }

    // 우선순위 변경 감사 로그
    private void publishPriorityChanged(Long organizationId, Long userId, OutboundOrder order,
                                        OutboundPriority previousPriority) {
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "OUTBOUND_PRIORITY_CHANGED",
                "OutboundOrder",
                order.getId(),
                "출고 우선순위: " + previousPriority + " -> " + order.getPriority()
        ));
    }

    // 출고 요청일은 신청 시각 기준 가장 이른 출고일 이후여야 한다(마감 시각 전 오늘, 이후 내일)
    private void validateRequestedDate(Long organizationId, LocalDateTime requestedDate) {
        OutboundRequestDatePolicy.validate(requestedDate, LocalDateTime.now(outboundClock), cutoffOf(organizationId));
    }

    // 조직의 당일 출고 마감 시각
    private LocalTime cutoffOf(Long organizationId) {
        return outboundSettingService.getCutoff(organizationId).cutoffTime();
    }

    // 등록 시 요청 조직 조회
    private Organization findOrganization(Long organizationId) {
        return organizationRepository.findById(organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "조직을 찾을 수 없습니다."));
    }

    // 감사 로그 컬럼 길이에 맞춘 요약, 메모 전문은 출고 요청에 보관
    private String fitSummary(String summary) {
        return summary.length() <= 255 ? summary : summary.substring(0, 252) + "...";
    }

    // 당일 출고 여부, 마감 시각은 요청일 검증에서 확인
    private boolean isToday(LocalDateTime requestedDate) {
        return requestedDate.toLocalDate().equals(LocalDate.now(outboundClock));
    }

    // 같은 조직의 출고 요청 조회
    private OutboundOrder findOrder(Long organizationId, Long id) {
        return outboundOrderRepository.findDetail(id, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
    }

    // 재고 충분 여부
    private boolean hasEnoughStock(Long organizationId, OutboundOrder outboundOrder) {
        Map<Long, Integer> requested = new HashMap<>();
        for (OutboundLine line : outboundOrder.getLines()) {
            requested.merge(line.getProductId(), line.getRequestedQuantity(), Integer::sum);
        }
        Map<Long, Integer> available;
        available = getAvailableQuantities(organizationId, outboundOrder);
        for (Long productId : requested.keySet()) {
            int requestedQty = requested.get(productId);
            int availableQty = available.getOrDefault(productId, 0);
            if (availableQty < requestedQty) {
                return false;
            }
        }
        return true;
    }

    // 상품별 출고 가능 수량 조회
    private Map<Long, Integer> getAvailableQuantities(Long organizationId, OutboundOrder outboundOrder) {
        List<Long> productIds = outboundOrder.getLines().stream()
                .map(OutboundLine::getProductId)
                .distinct()
                .toList();
        LocalDate baseDate = OutboundRequestDatePolicy.stockBaseDate(
                outboundOrder.getRequestedDate().toLocalDate(), LocalDate.now(outboundClock));
        return shippableStockPort.getShippableQuantities(organizationId, productIds, baseDate);
    }

    // 지난 출고 요청 복사
    @Transactional
    public OutboundOrderRes.OrderDto copy(Long organizationId, Long userId, Long id, OutboundOrderReq.CopyDto req) {
        OutboundOrder source = findOrder(organizationId, id);
        LocalDateTime requestedDate = req != null && req.requestedDate() != null ? req.requestedDate()
                : OutboundRequestDatePolicy.earliestRequestDate(LocalDateTime.now(outboundClock),
                        cutoffOf(organizationId)).atStartOfDay();
        validateRequestedDate(organizationId, requestedDate);
        Customer customer = customerService.getActiveCustomer(organizationId, source.getCustomer().getId());
        OutboundOrder order = OutboundOrder.create(findOrganization(organizationId), customer, requestedDate);
        order.changePriority(source.getPriority());
        for (OutboundLine line : source.getLines()) {
            order.addLine(findProduct(organizationId, line.getProductId()), line.getRequestedQuantity());
        }
        order.markSameDayTarget(isToday(order.getRequestedDate()));
        order.applyStockCheck(hasEnoughStock(organizationId, order));
        OutboundOrder saved = outboundOrderRepository.save(order);
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "OUTBOUND_REQUESTED",
                "OutboundOrder",
                saved.getId(),
                "출고 요청 복사, 원본 " + source.getId() + ", 상태 " + saved.getStatus()
        ));
        return new OutboundOrderRes.OrderDto(saved);
    }


}
