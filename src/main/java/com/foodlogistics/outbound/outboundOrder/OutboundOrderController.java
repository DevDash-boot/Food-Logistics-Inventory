package com.foodlogistics.outbound.outboundOrder;

import java.time.LocalDate;
import java.util.List;
import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.common.web.AllowedSort;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRes.OrderDto;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.format.annotation.DateTimeFormat;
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

    // 출고 요청 진행 이력
    @GetMapping("/api/outbound-orders/{id}/history")
    public ResponseEntity<ApiResponse<List<OutboundOrderRes.HistoryDto>>> history(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id) {
        return ApiResponse.ok(outboundOrderService.history(principal.organizationId(), id));
    }

    // 출고 요청 취소
    @PostMapping("/api/outbound-orders/{id}/cancel")
    public ResponseEntity<ApiResponse<OrderDto>> cancel(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody(required = false) OutboundOrderReq.CancelDto cancelDto) {
        OrderDto res = outboundOrderService.cancel(principal.organizationId(), principal.userId(), id, cancelDto);
        return ApiResponse.ok(res);
    }

    // 지난 출고 요청 복사
    @PostMapping("/api/outbound-orders/{id}/copy")
    public ResponseEntity<ApiResponse<OrderDto>> copy(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @RequestBody(required = false) OutboundOrderReq.CopyDto copyDto) {
        OrderDto res = outboundOrderService.copy(principal.organizationId(), principal.userId(), id, copyDto);
        return ApiResponse.created(res);
    }

    // 출고 요청일·출고처 변경
    @PatchMapping("/api/outbound-orders/{id}")
    public ResponseEntity<ApiResponse<OrderDto>> update(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody OutboundOrderReq.UpdateDto updateDto) {
        OrderDto res = outboundOrderService.update(principal.organizationId(), principal.userId(), id, updateDto);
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

    // 기간별 출고 실적
    @GetMapping("/api/outbound-orders/performance")
    public ResponseEntity<ApiResponse<List<OutboundOrderRes.PerformanceDto>>> performance(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "DATE") OutboundPerformanceGroup groupBy) {
        List<OutboundOrderRes.PerformanceDto> res = outboundOrderService.performance(principal.organizationId(), from, to, groupBy);
        return ApiResponse.ok(res);
    }
}
