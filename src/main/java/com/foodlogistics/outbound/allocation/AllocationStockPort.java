package com.foodlogistics.outbound.allocation;

import java.util.Collection;
import java.util.List;
import java.util.Map;

public interface AllocationStockPort {
    record StockCandidates(int minShippableDays, List<FefoAllocator.Candidate> candidates) { }
    StockCandidates getCandidatesForUpdate(Long organizationId, Long productId);
    void allocate(Long organizationId, Long userId, Long inventoryBalanceId, int quantity);
    void release(Long organizationId, Long userId, Long inventoryBalanceId, int quantity);
    Map<Long, String> getLocationCodes(Long organizationId, Collection<Long> inventoryBalanceIds);
}
