package com.foodlogistics.outbound.outboundOrder;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

// [임시 구현] B(재고관리)의 실제 ShippableStockPort 구현이 들어오면 이 클래스를 삭제하고 교체한다.
// 지금은 기존 동작과 같게 모든 상품의 출고 가능 수량을 100으로 돌려준다.
@Component
public class TemporaryShippableStockPort implements ShippableStockPort {

    private static final int TEMPORARY_SHIPPABLE_QUANTITY = 100;

    @Override
    public Map<Long, Integer> getShippableQuantities(Long organizationId, List<Long> productIds) {
        Map<Long, Integer> result = new HashMap<>();
        for (Long productId : productIds) {
            result.put(productId, TEMPORARY_SHIPPABLE_QUANTITY);
        }
        return result;
    }
}
