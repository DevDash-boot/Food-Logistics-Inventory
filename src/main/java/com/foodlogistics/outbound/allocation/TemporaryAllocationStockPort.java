package com.foodlogistics.outbound.allocation;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

// todo [임시 구현] B의 재고 API가 공개되면 C가 실제 어댑터를 쓰고 이 클래스를 삭제해 교체한다.
@Component
@RequiredArgsConstructor
public class TemporaryAllocationStockPort implements AllocationStockPort{
    private final Clock outboundClock;

    @Override
    public StockCandidates getCandidatesForUpdate(Long organizationId, Long productId) {
        LocalDate today = LocalDate.now(outboundClock);
        return new StockCandidates(1, List.of(
                new FefoAllocator.Candidate(1L, 1L, today.plusDays(30), 50),
                new FefoAllocator.Candidate(2L, 2L, today.plusDays(60), 50)));
    }

    @Override
    public void allocate(Long organizationId, Long userId, Long inventoryBalanceId, int quantity) {}

    @Override
    public void release(Long organizationId, Long userId, Long inventoryBalanceId, int quantity) {}
}
