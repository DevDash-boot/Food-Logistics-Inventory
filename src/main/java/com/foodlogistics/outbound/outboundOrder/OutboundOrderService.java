package com.foodlogistics.outbound.outboundOrder;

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
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    // 출고 요청 등록
    @Transactional
    public OutboundOrderRes.OrderDto create(Long organizationId, Long userId, OutboundOrderReq.CreateDto req) {
        Organization organization = organizationId == null ? null : findOrganization(organizationId);
        Customer customer = customerService.getActiveCustomer(organizationId, req.customerId());
        OutboundOrder order = OutboundOrder.create(organization, customer, req.requestedDate());
        if (req.priority() != null) {
            order.changePriority(req.priority());
        }
        validateRequestedDate(req.requestedDate());
        for (OutboundOrderReq.LineDto lineDto : req.lines()) {
            order.addLine(findProduct(organizationId, lineDto.productId()), lineDto.requestedQuantity());
        }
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
        return new OutboundOrderRes.OrderDto(order, getAvailableQuantities(organizationId, order));
    }

    // 출고 현황 요약 (상태별 건수, 오늘 출고 예정 건수, 긴급 대기 건수, 오늘 완료한 피킹 건수)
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

        return new OutboundOrderRes.SummaryDto(statusCounts, todayScheduled, urgentPending, todayPickingCompleted);
    }

    // 출고 요청 재고 확인 (조회 전용, 상태 변경 없음)
    public OutboundOrderRes.StockCheckDto stockCheck(Long organizationId, Long id) {
        OutboundOrder order = findOrder(organizationId, id);
        Map<Long, Integer> available = getAvailableQuantities(organizationId, order);
        return new OutboundOrderRes.StockCheckDto(order, available);
    }

    // 출고 요청 목록
    public PageResponse<OutboundOrderRes.OrderDto> search(Long organizationId,
                                                          OutboundOrderReq.SearchDto searchDto,
                                                          Pageable pageable) {
        // 날짜 조건(LocalDate)을 하루 단위 범위로 바꾼다: from은 그날 0시부터, to는 다음 날 0시 미만
        LocalDateTime from = searchDto.from() == null ? null : searchDto.from().atStartOfDay();
        LocalDateTime toExclusive = searchDto.to() == null ? null : searchDto.to().plusDays(1).atStartOfDay();
        Sort.Order priorityOrder = pageable.getSort().getOrderFor("priority");
        Page<OutboundOrder> pages;
        if (priorityOrder != null) {
            // 우선순위 정렬은 쿼리 안에 있어서 Pageable의 sort는 비워서 넘긴다 (남으면 order by 뒤에 덧붙는다)
            Pageable unsorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
            int sign = priorityOrder.isAscending() ? 1 : -1;
            pages = outboundOrderRepository.searchOrderedByPriority(organizationId, searchDto.status(),
                    from, toExclusive, searchDto.priority(), sign, unsorted);
        } else {
            pages = outboundOrderRepository.search(organizationId, searchDto.status(),
                    from, toExclusive, searchDto.priority(), pageable);
        }
        return PageResponse.from(pages.map(OutboundOrderRes.OrderDto::new));
    }

    // 우리 조직의 상품 조회
    private Product findProduct(Long organizationId, Long productId) {
        return productRepository.findByIdAndOrganizationId(productId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "상품을 찾을 수 없습니다."));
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
        // 감사 로그에 남길 변경 전 수량. 상태·라인 검증은 changeLineQuantity가 한다.
        Integer previousQuantity = order.getLines().stream()
                .filter(item -> item.getId().equals(lineId))
                .map(OutboundLine::getRequestedQuantity)
                .findFirst()
                .orElse(null);
        OutboundStatus previousStatus = order.getStatus();
        order.changeLineQuantity(lineId, req.requestedQuantity());
        order.applyStockCheck(hasEnoughStock(organizationId, order));
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "OUTBOUND_LINE_QUANTITY_CHANGED",
                "OutboundOrder",
                order.getId(),
                "출고 라인 " + lineId
                        + " 요청 수량: " + previousQuantity
                        + " -> " + req.requestedQuantity()
                        + ", 상태: " + previousStatus
                        + " -> " + order.getStatus()
        ));
        return new OutboundOrderRes.OrderDto(order);
    }

    // 출고 요청 취소
    @Transactional
    public OutboundOrderRes.OrderDto cancel(Long organizationId, Long userId, Long id) {
        OutboundOrder order = findOrderForModify(organizationId, id);
        OutboundStatus previousStatus = order.getStatus();
        order.cancel();
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "OUTBOUND_CANCELLED",
                "OutboundOrder",
                order.getId(),
                "출고 요청 상태: " + previousStatus
                        + " -> " + order.getStatus()
        ));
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
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId,
                userId,
                "OUTBOUND_PRIORITY_CHANGED",
                "OutboundOrder",
                order.getId(),
                "출고 우선순위: " + previousPriority + " -> " + order.getPriority()
        ));
        return new OutboundOrderRes.OrderDto(order);
    }

    // 출고 요청일은 신청 시각 기준 가장 이른 출고일 이후여야 한다(오전 12시 이전 오늘, 이후 내일)
    private void validateRequestedDate(LocalDateTime requestedDate) {
        OutboundRequestDatePolicy.validate(requestedDate, LocalDateTime.now(outboundClock));
    }

    // 등록 시 요청 조직 조회
    private Organization findOrganization(Long organizationId) {
        return organizationRepository.findById(organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "조직을 찾을 수 없습니다."));
    }

    // 같은 조직의 출고 요청 조회
    private OutboundOrder findOrder(Long organizationId, Long id) {
        return outboundOrderRepository.findDetail(id, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다."));
    }

    // 재고 충분 여부
    // TODO 머지 후 B 재고 연동(#5) 후 임시 구현 교체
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

    private Map<Long, Integer> getAvailableQuantities(Long organizationId, OutboundOrder outboundOrder) {
        List<Long> productIds = outboundOrder.getLines().stream()
                .map(OutboundLine::getProductId)
                .distinct()
                .toList();
        return shippableStockPort.getShippableQuantities(organizationId, productIds, outboundOrder.getRequestedDate().toLocalDate());
    }
}
