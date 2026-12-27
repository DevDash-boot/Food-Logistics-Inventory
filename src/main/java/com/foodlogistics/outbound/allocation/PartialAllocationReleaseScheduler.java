package com.foodlogistics.outbound.allocation;

import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// 부족한 요청끼리 재고를 나눠 잡고 함께 멈추지 않도록, 오래된 부분 할당을 풀고 다시 할당한다.
@Slf4j
@Component
public class PartialAllocationReleaseScheduler {
    private final AllocationRepository allocationRepository;
    private final OutboundOrderRepository outboundOrderRepository;
    private final AllocationService allocationService;
    private final Clock outboundClock;
    private final Duration releaseAfter;

    public PartialAllocationReleaseScheduler(AllocationRepository allocationRepository,
                                             OutboundOrderRepository outboundOrderRepository,
                                             AllocationService allocationService, Clock outboundClock,
                                             @Value("${outbound.partial-allocation.release-after}") Duration releaseAfter) {
        this.allocationRepository = allocationRepository;
        this.outboundOrderRepository = outboundOrderRepository;
        this.allocationService = allocationService;
        this.outboundClock = outboundClock;
        this.releaseAfter = releaseAfter;
    }

    // 모두 푼 다음에 다시 할당한다. 하나씩 풀고 할당하면 나머지가 잡은 재고 때문에 또 부족하다.
    @Scheduled(initialDelayString = "${outbound.partial-allocation.check-delay-ms}",
            fixedDelayString = "${outbound.partial-allocation.check-delay-ms}")
    public void releaseExpired() {
        LocalDateTime allocatedBefore = LocalDateTime.now(outboundClock).minus(releaseAfter);
        // 조직 ID → 푼 출고 요청 ID와 원래 할당한 사용자 ID
        Map<Long, Map<Long, Long>> released = new HashMap<>();
        for (AllocationRepository.ExpiredPartialRow row : allocationRepository.findExpiredPartials(allocatedBefore)) {
            try {
                allocationService.releaseExpiredPartial(row.organizationId(), row.outboundOrderId(), allocatedBefore)
                        .ifPresent(userId -> released.computeIfAbsent(row.organizationId(), id -> new HashMap<>())
                                .put(row.outboundOrderId(), userId));
            } catch (RuntimeException e) {
                log.warn("오래된 부분 할당 해제 실패. outboundOrderId={}", row.outboundOrderId(), e);
            }
        }
        released.forEach(this::allocateAgain);
    }

    // 일괄 할당과 같은 순서로, 전부 할당할 수 있는 요청만 다시 할당한다. 또 일부만 잡으면 같은 멈춤이 반복된다.
    private void allocateAgain(Long organizationId, Map<Long, Long> userIdByOrderId) {
        List<Long> orderedIds = outboundOrderRepository.findAllocatableIdsOrdered(
                organizationId, List.of(OutboundStatus.REQUESTED), userIdByOrderId.keySet());
        for (Long orderId : orderedIds) {
            try {
                if (allocationService.preview(organizationId, orderId).fullyAllocatable()) {
                    allocationService.allocate(organizationId, userIdByOrderId.get(orderId), orderId);
                }
            } catch (RuntimeException e) {
                log.warn("자동 해제한 출고 요청의 재할당 실패. outboundOrderId={}", orderId, e);
            }
        }
        log.info("오래된 부분 할당 자동 해제. organizationId={}, outboundOrderIds={}", organizationId, userIdByOrderId.keySet());
    }
}
