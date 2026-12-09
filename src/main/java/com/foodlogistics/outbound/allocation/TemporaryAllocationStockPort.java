package com.foodlogistics.outbound.allocation;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/*
 * [임시 구현] B의 실제 AllocationStockPort 구현이 들어오면 이 클래스를 삭제하고 교체한다.
 * - 후보는 고정값(LOT 2건, 합계 100개)이고 allocate·release는 아무것도 하지 않는다.
 * - 한계: 수량이 줄지 않아 서로 다른 출고 요청이 같은 재고를 또 할당받는다.
 *   중복·초과 할당과 동시성 테스트에는 쓰지 말고, 수량을 메모리에 관리하는 Fake를 src/test에 만든다.
 */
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
