package com.foodlogistics.outbound.outboundSetting;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalTime;

public class OutboundSettingRes {
    @Schema(name = "OutboundSettingDto")
    public record SettingDto(LocalTime cutoffTime) {
    }
}
