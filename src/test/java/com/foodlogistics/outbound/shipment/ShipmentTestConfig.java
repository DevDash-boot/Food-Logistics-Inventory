package com.foodlogistics.outbound.shipment;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

// 임시 구현(TemporaryShipmentStockPort) 대신 호출을 기록하는 Fake를 주입한다.
@TestConfiguration
public class ShipmentTestConfig {

    @Bean
    @Primary
    public FakeShipmentStockPort fakeShipmentStockPort() {
        return new FakeShipmentStockPort();
    }
}
