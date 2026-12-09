package com.foodlogistics.outbound.allocation;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class AllocationController {
    private final AllocationService allocationService;

    // 출고 요청 FEFO 재고 할당
    @PostMapping("/api/outbound-orders/{id}/allocate")
    public ResponseEntity<ApiResponse<AllocationRes.ResultDto>> allocate(
            @AuthenticationPrincipal JwtPrincipal principal, @PathVariable Long id) {
        AllocationRes.ResultDto res = allocationService.allocate(principal.organizationId(), principal.userId(), id);
        return ApiResponse.ok(res);
    }

    // 출고 요청의 LOT 할당 결과 조회
    @GetMapping("/api/outbound-orders/{id}/allocations")
    public ResponseEntity<ApiResponse<List<AllocationRes.AllocationDto>>> allocations(
            @AuthenticationPrincipal JwtPrincipal principal, @PathVariable Long id) {
        List<AllocationRes.AllocationDto> res = allocationService.getAllocations(principal.organizationId(), id);
        return ApiResponse.ok(res);
    }

    // 출고 요청 할당 해제
    @PostMapping("/api/outbound-orders/{id}/release")
    public ResponseEntity<ApiResponse<AllocationRes.ResultDto>> release(
            @AuthenticationPrincipal JwtPrincipal principal, @PathVariable Long id) {
        AllocationRes.ResultDto res = allocationService.release(principal.organizationId(), principal.userId(), id);
        return ApiResponse.ok(res);
    }
}
