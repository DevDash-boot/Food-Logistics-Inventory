package com.foodlogistics.outbound.lotRecall;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class LotRecallController {
    private final LotRecallService lotRecallService;

    // 리콜 등록
    @PostMapping("/api/lot-recalls")
    public ResponseEntity<ApiResponse<LotRecallRes.RegisterDto>> register(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody LotRecallReq.CreateDto createDto) {
        LotRecallRes.RegisterDto res = lotRecallService.register(principal.organizationId(), principal.userId(), createDto);
        return ApiResponse.created(res);
    }

    // 리콜 해제
    @PostMapping("/api/lot-recalls/{id}/release")
    public ResponseEntity<ApiResponse<LotRecallRes.RecallDto>> release(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id) {
        LotRecallRes.RecallDto res = lotRecallService.release(principal.organizationId(), principal.userId(), id);
        return ApiResponse.ok(res);
    }

    // 리콜 중인 목록
    @GetMapping("/api/lot-recalls")
    public ResponseEntity<ApiResponse<List<LotRecallRes.RecallDto>>> list(
            @AuthenticationPrincipal JwtPrincipal principal) {
        List<LotRecallRes.RecallDto> res = lotRecallService.list(principal.organizationId());
        return ApiResponse.ok(res);
    }
}
