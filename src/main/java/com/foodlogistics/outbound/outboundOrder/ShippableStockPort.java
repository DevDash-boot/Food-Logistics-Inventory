package com.foodlogistics.outbound.outboundOrder;

import java.util.List;
import java.util.Map;

// 출고가 재고에 필요로 하는 기능
public interface ShippableStockPort {
    Map<Long, Integer> getShippableQuantities(Long organizationId, List<Long> productIds);
}
