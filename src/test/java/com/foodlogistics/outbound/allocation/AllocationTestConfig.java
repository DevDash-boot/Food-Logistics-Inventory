package com.foodlogistics.outbound.allocation;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

// 할당 테스트에서 임시 구현(InventoryAllocationStockAdapter) 대신 수량을 관리하는 Fake를 주입한다.
@TestConfiguration
public class AllocationTestConfig {

    @Bean
    @Primary
    public FakeAllocationStockPort fakeAllocationStockPort() {
        return new FakeAllocationStockPort();
    }
}
