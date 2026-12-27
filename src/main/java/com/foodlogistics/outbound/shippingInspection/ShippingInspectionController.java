package com.foodlogistics.outbound.shippingInspection;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequiredArgsConstructor
public class ShippingInspectionController {
    private final ShippingInspectionService shippingInspectionService;

    // 출고 검수 등록
    @PostMapping("/api/outbound-orders/{id}/inspection")
    public ResponseEntity<ApiResponse<ShippingInspectionRes.InspectionDto>> create(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody ShippingInspectionReq.CreateDto createDto){
        ShippingInspectionRes.InspectionDto res = shippingInspectionService
                .inspect(principal.organizationId(), principal.userId(), id, createDto);
        return ApiResponse.created(res);
    }

    // 검수 불합격 사유별 통계
    @GetMapping("/api/shipping-inspections/fail-reasons")
    public ResponseEntity<ApiResponse<List<ShippingInspectionRes.FailReasonDto>>> failReasons(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to){
        List<ShippingInspectionRes.FailReasonDto> res = shippingInspectionService.failReasons(principal.organizationId(), from, to);
        return ApiResponse.ok(res);
    }
}
