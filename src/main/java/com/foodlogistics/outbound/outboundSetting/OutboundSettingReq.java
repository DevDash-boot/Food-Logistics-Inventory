package com.foodlogistics.outbound.outboundSetting;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.time.LocalTime;

public class OutboundSettingReq {
    @Schema(name = "OutboundSettingCutoffDto")
    public record CutoffDto(
            @NotNull(message = "마감시간은 필수입니다")LocalTime cutoffTime){}
}
