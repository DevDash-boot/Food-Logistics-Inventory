package com.foodlogistics.outbound.outboundOrder;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// 테스트 전용 가짜 재고 구현. B의 실제 구현이 붙기 전까지 테스트에서 주입해 사용한다.
// 운영 빈으로 등록하지 않는다(@Component 금지).
public class FakeShippableStockPort implements ShippableStockPort {

    private final Map<Long, Integer> shippableByProduct = new HashMap<>();
    private Integer defaultQuantity;
    private LocalDate lastBaseDate;

    // 마지막으로 받은 판정 기준일
    public LocalDate lastBaseDate() {
        return lastBaseDate;
    }

    // put하지 않은 상품에 돌려줄 수량. 지정하지 않으면 put한 상품만 돌려준다.
    public FakeShippableStockPort defaultQuantity(int quantity) {
        this.defaultQuantity = quantity;
        return this;
    }

    public FakeShippableStockPort put(Long productId, int shippableQuantity) {
        shippableByProduct.put(productId, shippableQuantity);
        return this;
    }

    @Override
    public Map<Long, Integer> getShippableQuantities(Long organizationId, List<Long> productIds, LocalDate baseDate) {
        lastBaseDate = baseDate;
        Map<Long, Integer> result = new HashMap<>();
        for (Long productId : productIds) {
            if (shippableByProduct.containsKey(productId)) {
                result.put(productId, shippableByProduct.get(productId));
            } else if (defaultQuantity != null) {
                result.put(productId, defaultQuantity);
            }
        }
        return result;
    }
}
