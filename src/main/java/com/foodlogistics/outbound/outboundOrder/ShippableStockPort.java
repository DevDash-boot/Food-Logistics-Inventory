package com.foodlogistics.outbound.outboundOrder;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

// 출고 요청 접수 때 상품별 출고 가능 수량을 조회한다. 기준일(baseDate)은 출고 요청일이다.
public interface ShippableStockPort {
    Map<Long, Integer> getShippableQuantities(Long organizationId, List<Long> productIds, LocalDate baseDate);
}
