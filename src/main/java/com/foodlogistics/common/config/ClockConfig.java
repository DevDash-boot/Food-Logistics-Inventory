package com.foodlogistics.common.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

// 업무 시간대 Asia/Seoul 현재 시각
@Configuration
public class ClockConfig {

    @Bean
    public Clock businessClock() {
        return Clock.system(ZoneId.of("Asia/Seoul"));
    }
}
