package com.foodlogistics.outbound.lotTrace;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class LotTraceController {

    private final LotTraceService lotTraceService;

    // LOT 번호 일부로 추적 후보 조회
    @GetMapping("/api/outbound-orders/lot-trace/lots")
    public ResponseEntity<ApiResponse<List<LotTraceRes.LotDto>>> searchLots(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(defaultValue = "") String keyword) {
        return ApiResponse.ok(lotTraceService.searchLots(principal.organizationId(), keyword));
    }

    // LOT가 나간 출고처·수량·출고일 조회
    @GetMapping("/api/outbound-orders/lot-trace")
    public ResponseEntity<ApiResponse<LotTraceRes.TraceDto>> trace(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam Long lotId) {
        LotTraceRes.TraceDto res = lotTraceService.trace(principal.organizationId(), lotId);
        return ApiResponse.ok(res);
    }
}
