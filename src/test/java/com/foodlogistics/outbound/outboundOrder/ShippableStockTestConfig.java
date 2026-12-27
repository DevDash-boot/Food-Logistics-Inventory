package com.foodlogistics.outbound.outboundOrder;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

// 출고 요청 등록·재고 확인 테스트에서 실제 재고 대신 모든 상품을 100개로 보는 Fake를 주입한다.
// 실제 재고로 출고 가능 수량을 구하는 동작은 InventoryShippableStockAdapterIntegrationTest가 확인한다.
@TestConfiguration
public class ShippableStockTestConfig {

    public static final int SHIPPABLE_QUANTITY = 100;

    @Bean
    @Primary
    public FakeShippableStockPort fakeShippableStockPort() {
        return new FakeShippableStockPort().defaultQuantity(SHIPPABLE_QUANTITY);
    }
}
