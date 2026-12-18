package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.common.web.AllowedSort;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRes.OrderDto;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class OutboundOrderController {
    private final OutboundOrderService outboundOrderService;

    // 출고 요청 목록.
    @GetMapping("/api/outbound-orders")
    public ResponseEntity<ApiResponse<PageResponse<OrderDto>>> search(
            @AuthenticationPrincipal JwtPrincipal principal,
            @ParameterObject @ModelAttribute OutboundOrderReq.SearchDto searchDto,
            @ParameterObject @AllowedSort({"requestedDate", "id", "priority"}) Pageable pageable) {
        PageResponse<OrderDto> res = outboundOrderService.search(principal.organizationId(), searchDto, pageable);
        return ApiResponse.ok(res);
    }

    // 출고 요청 등록
    @PostMapping("/api/outbound-orders")
    public ResponseEntity<ApiResponse<OrderDto>> create(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody OutboundOrderReq.CreateDto createDto) {
        OrderDto res = outboundOrderService.create(principal.organizationId(), principal.userId(), createDto);
        return ApiResponse.created(res);
    }

    // 출고 요청 상세
    @GetMapping("/api/outbound-orders/{id}")
    public ResponseEntity<ApiResponse<OrderDto>> detail(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id) {
        OrderDto res = outboundOrderService.detail(principal.organizationId(), id);
        return ApiResponse.ok(res);
    }

    // 출고 요청 상품 수량 수정
    @PatchMapping("/api/outbound-orders/{id}/lines/{lineId}")
    public ResponseEntity<ApiResponse<OrderDto>> changeQuantity(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id, @PathVariable Long lineId,
            @Valid @RequestBody OutboundOrderReq.ChangeQuantityDto changeQuantityDto) {
        OrderDto res = outboundOrderService.changeQuantity(principal.organizationId(), principal.userId(), id, lineId, changeQuantityDto);
        return ApiResponse.ok(res);
    }

    // 출고 현황 요약
    @GetMapping("/api/outbound-orders/summary")
    public ResponseEntity<ApiResponse<OutboundOrderRes.SummaryDto>> summary(
            @AuthenticationPrincipal JwtPrincipal principal) {
        OutboundOrderRes.SummaryDto res = outboundOrderService.summary(principal.organizationId());
        return ApiResponse.ok(res);
    }

    // 출고 요청 재고 확인 (조회 전용)
    @GetMapping("/api/outbound-orders/{id}/stock-check")
    public ResponseEntity<ApiResponse<OutboundOrderRes.StockCheckDto>> stockCheck(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id) {
        OutboundOrderRes.StockCheckDto res = outboundOrderService.stockCheck(principal.organizationId(), id);
        return ApiResponse.ok(res);
    }

    // 출고 요청 취소
    @PostMapping("/api/outbound-orders/{id}/cancel")
    public ResponseEntity<ApiResponse<OrderDto>> cancel(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id) {
        OrderDto res = outboundOrderService.cancel(principal.organizationId(), principal.userId(), id);
        return ApiResponse.ok(res);
    }

    // 출고 우선순위 변경
    @PatchMapping("/api/outbound-orders/{id}/priority")
    public ResponseEntity<ApiResponse<OrderDto>> changePriority(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody OutboundOrderReq.ChangePriorityDto changePriorityDto) {
        OrderDto res = outboundOrderService.changePriority(principal.organizationId(), principal.userId(), id,
                changePriorityDto.priority());
        return ApiResponse.ok(res);
    }
}
