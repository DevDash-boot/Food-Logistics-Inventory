package com.foodlogistics.outbound.outboundSetting;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class OutboundSettingController {
    private final OutboundSettingService outboundSettingService;

    // 당일 출고 마감 시각 조회
    @GetMapping("/api/outbound-settings")
    public ResponseEntity<ApiResponse<OutboundSettingRes.SettingDto>> cutoff(
            @AuthenticationPrincipal JwtPrincipal principal) {
        OutboundSettingRes.SettingDto res = outboundSettingService.getCutoff(principal.organizationId());
        return ApiResponse.ok(res);
    }

    // 당일 출고 마감 시각 변경
    @PutMapping("/api/outbound-settings/cutoff")
    public ResponseEntity<ApiResponse<OutboundSettingRes.SettingDto>> changeCutoff(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody OutboundSettingReq.CutoffDto cutoffDto) {
        OutboundSettingRes.SettingDto res = outboundSettingService
                .changeCutoff(principal.organizationId(), principal.userId(), cutoffDto.cutoffTime());
        return ApiResponse.ok(res);
    }
}
