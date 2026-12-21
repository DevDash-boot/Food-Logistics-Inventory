package com.foodlogistics.outbound.allocation;

import com.foodlogistics.outbound.lotRecall.LotRecallRepository;
import com.foodlogistics.outbound.outboundOrder.ShippableStockPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InventoryShippableStockAdapter implements ShippableStockPort {
    private final AllocationStockPort allocationStockPort;
    private final LotRecallRepository lotRecallRepository;

    // 실제 재고로 상품별 출고 가능 수량을 구한다
    @Override
    public Map<Long, Integer> getShippableQuantities(Long organizationId, List<Long> productIds, LocalDate baseDate) {
        // 리콜 중인 LOT는 할당에서 빠지므로 출고 가능 수량에서도 뺀다. 한 번만 조회한다.
        Set<Long> recalledLotIds = lotRecallRepository.findActive(organizationId).stream()
                .map(recall -> recall.getInventoryLot().getId())
                .collect(Collectors.toSet());
        Map<Long, Integer> result = new HashMap<>();
        for (Long productId : productIds) {
            AllocationStockPort.StockCandidates stockCandidates = allocationStockPort.getCandidates(organizationId, productId);
            List<FefoAllocator.Candidate> candidates = stockCandidates.candidates().stream()
                    .filter(candidate -> !recalledLotIds.contains(candidate.inventoryLotId()))
                    .toList();
            // 후보가 없는 상품도 0으로 넣어 호출하는 쪽이 값 유무를 따로 살피지 않게 한다.
            result.put(productId, FefoAllocator.shippableQuantity(candidates, baseDate, stockCandidates.minShippableDays()));
        }
        return result;
    }
}
