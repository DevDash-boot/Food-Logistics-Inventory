package com.foodlogistics.outbound.shippingInspection;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ShippingInspectionController {
    private final ShippingInspectionService shippingInspectionService;

    @PostMapping("/api/outbound-orders/{id}/inspection")
    public ResponseEntity<ApiResponse<ShippingInspectionRes.InspectionDto>> create(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody ShippingInspectionReq.CreateDto createDto){
        ShippingInspectionRes.InspectionDto res = shippingInspectionService
                .inspect(principal.organizationId(), principal.userId(), id, createDto);
        return ApiResponse.created(res);
    }
}
