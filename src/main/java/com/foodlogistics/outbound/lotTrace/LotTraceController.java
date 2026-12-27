package com.foodlogistics.outbound.lotTrace;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class LotTraceController {

    private final LotTraceService lotTraceService;

    // LOT가 나간 출고처·수량·출고일 조회
    @GetMapping("/api/outbound-orders/lot-trace")
    public ResponseEntity<ApiResponse<LotTraceRes.TraceDto>> trace(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam Long lotId) {
        LotTraceRes.TraceDto res = lotTraceService.trace(principal.organizationId(), lotId);
        return ApiResponse.ok(res);
    }
}
