package com.foodlogistics.outbound.allocation;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class AllocationBatchService {
    private static final List<OutboundStatus> ALLOCATABLE = List.of(OutboundStatus.REQUESTED, OutboundStatus.WAITING_STOCK);

    private final OutboundOrderRepository outboundOrderRepository;
    private final AllocationRepository allocationRepository;
    private final AllocationService allocationService;

    // 여러 요청을 순거대로 처리 조율
    public AllocationRes.BatchDto allocateBatch(Long organizationId, Long userId, AllocationReq.BatchDto req) {
        Set<Long> requestedIds = new LinkedHashSet<>(req.outboundOrderIds());
        List<Long> orderedIds = outboundOrderRepository.findAllocatableIdsOrdered(organizationId, ALLOCATABLE, requestedIds);
        List<AllocationRes.BatchItemDto> items = new ArrayList<>();
        for (Long id : orderedIds) {
            items.add(allocateOne(organizationId, userId, id));
        }
        Set<Long> processed = new LinkedHashSet<>(orderedIds);
        for (Long id : requestedIds) {
            if (!processed.contains(id)) {
                items.add(new AllocationRes.BatchItemDto(id, AllocationRes.BatchOutcome.SKIPPED, 0,
                        "할당할 수 있는 출고 요청이 아닙니다."));
            }
        }
        return summarize(requestedIds.size(), items);
    }

    // 요청 1건을 할당하고 결과 분류
    private AllocationRes.BatchItemDto allocateOne(Long organizationId, Long userId, Long outboundOrderId) {
        if (!allocationRepository.findByOutboundOrderIdAndAllocationStatus(outboundOrderId, AllocationStatus.ALLOCATED).isEmpty()) {
            return new AllocationRes.BatchItemDto(outboundOrderId, AllocationRes.BatchOutcome.SKIPPED, 0,
                    "이미 할당된 출고 요청입니다.");
        }
        try {
            AllocationRes.ResultDto result = allocationService.allocate(organizationId, userId, outboundOrderId);
            int quantity = result.allocations().stream().mapToInt(AllocationRes.AllocationDto::quantity).sum();
            AllocationRes.BatchOutcome outcome = result.status() == OutboundStatus.ALLOCATED
                    ? AllocationRes.BatchOutcome.ALLOCATED : AllocationRes.BatchOutcome.WAITING_STOCK;
            return new AllocationRes.BatchItemDto(outboundOrderId, outcome, quantity, null);
        } catch (ApiException e) {
            return failed(outboundOrderId, e.getMessage());
        } catch (ConcurrencyFailureException e) {
            log.warn("일괄 할당 중 잠금 충돌 outboundOrderId={}", outboundOrderId, e);
            return failed(outboundOrderId, "다른 요청과 충돌했습니다. 잠시 후 다시 시도해 주세요.");
        }
    }

    // 실패 항목 생성
    private AllocationRes.BatchItemDto failed(Long outboundOrderId, String message) {
        return new AllocationRes.BatchItemDto(outboundOrderId, AllocationRes.BatchOutcome.FAILED, 0, message);
    }

    // 항목별 결과를 건수로 집계
    private AllocationRes.BatchDto summarize(int requested, List<AllocationRes.BatchItemDto> items) {
        return new AllocationRes.BatchDto(requested, count(items, AllocationRes.BatchOutcome.ALLOCATED),
                count(items, AllocationRes.BatchOutcome.WAITING_STOCK), count(items, AllocationRes.BatchOutcome.SKIPPED),
                count(items, AllocationRes.BatchOutcome.FAILED), items);
    }

    // 결과별 항목 수 계산
    private int count(List<AllocationRes.BatchItemDto> items, AllocationRes.BatchOutcome outcome) {
        return (int) items.stream().filter(item -> item.outcome() == outcome).count();
    }
}