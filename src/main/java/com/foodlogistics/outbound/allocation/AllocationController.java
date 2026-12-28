package com.foodlogistics.outbound.allocation;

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
public class AllocationController {
    private final AllocationService allocationService;
    private final AllocationBatchService allocationBatchService;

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

    // 출고 요청 할당 미리 보기
    @GetMapping("/api/outbound-orders/{id}/allocation-preview")
    public ResponseEntity<ApiResponse<AllocationRes.PreviewDto>> preview(
            @AuthenticationPrincipal JwtPrincipal principal, @PathVariable Long id) {
        AllocationRes.PreviewDto res = allocationService.preview(principal.organizationId(), id);
        return ApiResponse.ok(res);
    }

    // 재고 일부만 잡은 채 오래 기다리는 출고 요청 조회
    @GetMapping("/api/outbound-orders/partial-allocations")
    public ResponseEntity<ApiResponse<List<AllocationRes.PartialAllocationDto>>> partialAllocations(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(defaultValue = "1440") int minutes) {
        return ApiResponse.ok(allocationService.partialAllocations(principal.organizationId(), minutes));
    }

    // 여러 출고 요청 우선순위 순 일괄 할당
    @PostMapping("/api/outbound-orders/allocate-batch")
    public ResponseEntity<ApiResponse<AllocationRes.BatchDto>> batch(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody AllocationReq.BatchDto req){
        AllocationRes.BatchDto res = allocationBatchService.allocateBatch(principal.organizationId(),
                principal.userId(), req);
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
