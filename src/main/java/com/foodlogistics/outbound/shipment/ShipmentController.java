package com.foodlogistics.outbound.shipment;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ShipmentController {
    private final ShipmentService shipmentService;

    @PostMapping("/api/outbound-orders/{id}/confirm")
    public ResponseEntity<ApiResponse<ShipmentRes.ConfirmDto>> confirm(
            @AuthenticationPrincipal JwtPrincipal principal, @PathVariable Long id){
        ShipmentRes.ConfirmDto res = shipmentService.confirm(principal.organizationId(), principal.userId(), id);
        return ApiResponse.ok(res);
    }
}