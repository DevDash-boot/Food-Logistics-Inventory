package com.foodlogistics.outbound.shipment;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class ShipmentController {
    private final ShipmentService shipmentService;

    // 출고 확정
    @PostMapping("/api/outbound-orders/{id}/confirm")
    public ResponseEntity<ApiResponse<ShipmentRes.ConfirmDto>> confirm(
            @AuthenticationPrincipal JwtPrincipal principal, @PathVariable Long id){
        ShipmentRes.ConfirmDto res = shipmentService.confirm(principal.organizationId(), principal.userId(), id);
        return ApiResponse.ok(res);
    }

    // 출고 확정 결과 재조회
    @GetMapping("/api/outbound-orders/{id}/shipment")
    public ResponseEntity<ApiResponse<ShipmentRes.ShipmentDto>> shipment(
            @AuthenticationPrincipal JwtPrincipal principal, @PathVariable Long id){
        ShipmentRes.ShipmentDto res = shipmentService.getShipment(principal.organizationId(), id);
        return ApiResponse.ok(res);
    }
}