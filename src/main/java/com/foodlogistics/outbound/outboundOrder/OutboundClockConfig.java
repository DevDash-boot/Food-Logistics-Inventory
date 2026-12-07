package com.foodlogistics.outbound.outboundOrder;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

// 출고 요청일 판단에 쓰는 현재 시각 (업무 시간대 Asia/Seoul)
@Configuration
public class OutboundClockConfig {

    @Bean
    public Clock outboundClock() {
        return Clock.system(ZoneId.of("Asia/Seoul"));
    }
}
