package com.foodlogistics.inventory.domain.inventoryAdjustment;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.inventory.domain.inventoryAdjustment.dto.InventoryAdjustmentRequest;
import com.foodlogistics.inventory.domain.inventoryAdjustment.dto.InventoryAdjustmentResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class InventoryAdjustmentController {

    private final InventoryAdjustmentService inventoryAdjustmentService;

    // 재고 조정 승인 및 실제 재고 반영
    @PostMapping("/api/inventory/adjustments")
    public ResponseEntity<ApiResponse<InventoryAdjustmentResponse.AddAdjustment>> addAdjustment(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @Valid @RequestBody InventoryAdjustmentRequest.AddAdjustment request
    ) {
        InventoryAdjustment adjustment =
                inventoryAdjustmentService.addAdjustment(
                        jwtPrincipal.organizationId(),
                        jwtPrincipal.userId(),
                        request
                );

        return ApiResponse.created(
                InventoryAdjustmentResponse.AddAdjustment.from(adjustment)
        );
    }
}
