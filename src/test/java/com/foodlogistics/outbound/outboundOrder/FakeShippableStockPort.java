package com.foodlogistics.outbound.outboundOrder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

// 테스트 전용 가짜 재고 구현. B의 실제 구현이 붙기 전까지 테스트에서 주입해 사용한다.
// 운영 빈으로 등록하지 않는다(@Component 금지).
public class FakeShippableStockPort implements ShippableStockPort {

    private final Map<Long, Integer> shippableByProduct = new HashMap<>();

    public FakeShippableStockPort put(Long productId, int shippableQuantity) {
        shippableByProduct.put(productId, shippableQuantity);
        return this;
    }

    @Override
    public Map<Long, Integer> getShippableQuantities(Long organizationId, List<Long> productIds) {
        Map<Long, Integer> result = new HashMap<>();
        for (Long productId : productIds) {
            if (shippableByProduct.containsKey(productId)) {
                result.put(productId, shippableByProduct.get(productId));
            }
        }
        return result;
    }
}
