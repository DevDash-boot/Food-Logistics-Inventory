package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/inbound-orders")
public class InboundController {
    private final InboundOrderService inboundOrderService;

    // 입고 요청 등록
    @PostMapping
    public ResponseEntity<ApiResponse<InboundOrderRes.InboundRes>> create(@AuthenticationPrincipal JwtPrincipal jwtPrincipal ,
                       @Valid @RequestBody InboundOrderReq.OrderReq orderReq){
        InboundOrderRes.InboundRes res = inboundOrderService.createOrder(jwtPrincipal , orderReq);
        return ApiResponse.created(res);
    }

    // 검수
    @PostMapping("/{id}/inspection")
    public ResponseEntity<ApiResponse<InboundOrderRes.ReceivingInspectionRes>> inspection(
            @PathVariable Long id , @AuthenticationPrincipal JwtPrincipal jwtPrincipal ,
            @Valid @RequestBody InboundOrderReq.OrderInspectionReq inspectionReq) {

        InboundOrderRes.ReceivingInspectionRes res = inboundOrderService.inspection(jwtPrincipal , inspectionReq , id);

        return ApiResponse.ok(res);
    }


}
