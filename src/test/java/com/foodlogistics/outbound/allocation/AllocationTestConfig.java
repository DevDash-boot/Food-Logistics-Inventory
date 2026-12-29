package com.foodlogistics.outbound.allocation;

import jakarta.persistence.EntityManagerFactory;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

// 할당 테스트에서 임시 구현(InventoryAllocationStockAdapter) 대신 수량을 관리하는 Fake를 주입한다.
@TestConfiguration
public class AllocationTestConfig {

    @Bean
    @Primary
    // 테이블을 만든 뒤에 준비하도록 EntityManagerFactory를 함께 받는다
    public FakeAllocationStockPort fakeAllocationStockPort(JdbcTemplate jdbc, EntityManagerFactory tables) {
        return new FakeAllocationStockPort(new StockRows(jdbc));
    }
}
