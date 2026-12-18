package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.common.web.AllowedSort;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/inbound-orders")
public class InboundController {
    private final InboundOrderService inboundOrderService;

    /// 입고 요청 등록
    @PostMapping
    public ResponseEntity<ApiResponse<InboundOrderRes.InboundRes>> create(@AuthenticationPrincipal JwtPrincipal jwtPrincipal ,
                       @Valid @RequestBody InboundOrderReq.OrderReq orderReq){
        InboundOrderRes.InboundRes res = inboundOrderService.createOrder(jwtPrincipal , orderReq);
        return ApiResponse.created(res);
    }

    /// 검수
    @PostMapping("/{id}/inspection")
    public ResponseEntity<ApiResponse<InboundOrderRes.ReceivingInspectionRes>> inspection(
            @PathVariable Long id , @AuthenticationPrincipal JwtPrincipal jwtPrincipal ,
            @Valid @RequestBody InboundOrderReq.OrderInspectionReq inspectionReq) {
        InboundOrderRes.ReceivingInspectionRes res = inboundOrderService.inspection(jwtPrincipal , inspectionReq , id);

        return ApiResponse.ok(res);
    }

    /// 입고 확정
    @PostMapping("/{id}/confirm")
    public ResponseEntity<ApiResponse<InboundOrderRes.ConfirmRes>> confirm(@PathVariable Long id , @AuthenticationPrincipal JwtPrincipal jwtPrincipal){
        InboundOrderRes.ConfirmRes res = inboundOrderService.confirm(jwtPrincipal , id);
        return ApiResponse.ok(res);
    }

    ///입고등록서 목록 조회
    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<InboundOrderRes.InboundListRes>>> inboundList(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal ,
            @RequestParam(required = false) InboundStatus status , @RequestParam(required = false) Long supplierId ,
            @ParameterObject @AllowedSort({"id" , "expectedDate" , "createdAt"}) Pageable pageable){
            return ApiResponse.ok(inboundOrderService.inboundList(jwtPrincipal , status , supplierId , pageable));
    }

    /// 입고등록서 상세 조회.
    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<InboundOrderRes.InboundDetailRes>> inboundDetailList(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal , @PathVariable(name = "id") Long orderId) {
            return ApiResponse.ok(inboundOrderService.inboundDetailList(jwtPrincipal , orderId));
    }

    /// 입고 요청 상세항목 수정 및 삭제.
    @PatchMapping("/{id}")
    public ResponseEntity<ApiResponse<InboundOrderRes.InboundRes>> update(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal , @PathVariable(name = "id") Long orderId ,
            @Valid @RequestBody InboundOrderReq.UpdateOrderReq req){

        return ApiResponse.ok(inboundOrderService.update(jwtPrincipal , orderId , req));
    }

    /// 입고건 요청 자체를 취소.
    @PostMapping("/{id}/cancel")
    public ResponseEntity<ApiResponse<Void>> cancel(@PathVariable(name = "id") Long orderId ,
                                                    @AuthenticationPrincipal JwtPrincipal jwtPrincipal) {
        inboundOrderService.cancel(jwtPrincipal , orderId);
        return ApiResponse.ok();
    }
}
