package com.foodlogistics.outbound.shipment;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

// 실제 재고 어댑터 대신 호출을 기록하는 Fake를 주입한다. 실제 재고 차감은 ShipmentRealStockTest가 확인한다.
@TestConfiguration
public class ShipmentTestConfig {

    @Bean
    @Primary
    public FakeShipmentStockPort fakeShipmentStockPort() {
        return new FakeShipmentStockPort();
    }
}
