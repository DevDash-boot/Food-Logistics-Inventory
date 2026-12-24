package com.foodlogistics.outbound.lotRecall;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.common.audit.AuditLogEvent;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.outbound.allocation.Allocation;
import com.foodlogistics.outbound.allocation.AllocationRepository;
import com.foodlogistics.outbound.lotTrace.LotTraceRes;
import com.foodlogistics.outbound.lotTrace.LotTraceService;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LotRecallService {
    private final LotRecallRepository lotRecallRepository;
    private final OrganizationRepository organizationRepository;
    private final AllocationRepository allocationRepository;
    private final LotTraceService lotTraceService;
    private final ApplicationEventPublisher eventPublisher;

    // 리콜 등록: 이미 나간 출고처를 함께 돌려준다
    @Transactional
    public LotRecallRes.RegisterDto register(Long organizationId, Long userId, LotRecallReq.CreateDto createDto) {
        Long lotId = createDto.lotId();
        // 동시 등록을 막는 LOT 잠금, 이후 조회보다 먼저 실행
        InventoryLot lot = allocationRepository.findLotForUpdate(lotId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "LOT를 찾을 수 없습니다."));
        LotTraceRes.TraceDto trace = lotTraceService.trace(organizationId, lotId);
        // 이미 리콜 중이면 409
        if (lotRecallRepository.existsActive(organizationId, lotId)) {
            throw new ApiException(ErrorCode.DUPLICATE_REQUEST, "이미 리콜 중인 LOT입니다.");
        }
        // 연관관계에 넣을 객체 조회
        Organization organization = organizationRepository.findById(organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
        // 저장 + 감사 로그
        LotRecall saved = lotRecallRepository.save(LotRecall.create(organization, lot, createDto.reason()));
        publishAudit(organizationId, userId, "LOT_RECALL_REGISTERED", saved,
                "LOT " + lotId + " 리콜 등록");

        return new LotRecallRes.RegisterDto(new LotRecallRes.RecallDto(saved), trace.shipments(),
                pendingOrders(organizationId, lotId));
    }

    // 리콜 LOT를 잡고 있는 출고 요청별 수량
    private List<LotRecallRes.PendingOrderDto> pendingOrders(Long organizationId, Long lotId) {
        return allocationRepository.findPendingAllocations(lotId, organizationId).stream()
                .collect(Collectors.groupingBy(allocation -> allocation.getOutboundOrder().getId(),
                        LinkedHashMap::new, Collectors.toList()))
                .values().stream()
                .map(allocations -> {
                    OutboundOrder order = allocations.get(0).getOutboundOrder();
                    return new LotRecallRes.PendingOrderDto(order.getId(), order.getCustomer().getName(),
                            order.getStatus(), order.getRequestedDate(),
                            allocations.stream().mapToInt(Allocation::getQuantity).sum());
                })
                .toList();
    }

    // 리콜 해제
    @Transactional
    public LotRecallRes.RecallDto release(Long organizationId, Long userId, Long recallId) {
        LotRecall recall = lotRecallRepository.findForUpdateByIdAndOrganizationId(recallId, organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "리콜을 찾을 수 없습니다."));
        recall.release();
        publishAudit(organizationId, userId, "LOT_RECALL_RELEASED", recall,
                "LOT " + recall.getInventoryLot().getId() + " 리콜 해제");

        return new LotRecallRes.RecallDto(recall);
    }

    // 리콜 중인 목록
    public List<LotRecallRes.RecallDto> list(Long organizationId) {
        return lotRecallRepository.findActive(organizationId)
                .stream().map(LotRecallRes.RecallDto::new).toList();
    }

    // 감사 로그
    private void publishAudit(Long organizationId, Long userId, String action, LotRecall recall, String description) {
        eventPublisher.publishEvent(new AuditLogEvent(
                organizationId, userId, action, "LotRecall", recall.getId(), description));
    }
}
