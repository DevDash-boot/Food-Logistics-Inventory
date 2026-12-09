package com.foodlogistics.outbound.allocation;

import java.util.List;

public interface AllocationStockPort {
    record StockCandidates(int minShippableDays, List<FefoAllocator.Candidate> candidates) { }
    StockCandidates getCandidatesForUpdate(Long organizationId, Long productId);
    void allocate(Long organizationId, Long userId, Long inventoryBalanceId, int quantity);
    void release(Long organizationId, Long userId, Long inventoryBalanceId, int quantity);
}
