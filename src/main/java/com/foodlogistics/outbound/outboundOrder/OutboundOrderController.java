package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRes.OrderDto;

@RestController
@RequiredArgsConstructor
public class OutboundOrderController {
    private final OutboundOrderService outboundOrderService;

    // todo - 임시 조직 id
    private final Long TEMP_ORG_ID = 1L;

    // 출고 요청 목록
    @GetMapping("/api/outbound-orders")
    public ResponseEntity<ApiResponse<PageResponse<OrderDto>>> search(
            @ParameterObject @ModelAttribute OutboundOrderReq.SearchDto searchDto,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        PageResponse<OrderDto> res = outboundOrderService.search(TEMP_ORG_ID, searchDto, pageable);
        return ApiResponse.ok(res);
    }

    // 출고 요청 등록
    @PostMapping("/api/outbound-orders")
    public ResponseEntity<ApiResponse<OrderDto>> create(
            @Valid @RequestBody OutboundOrderReq.CreateDto createDto) {
        OrderDto res = outboundOrderService.create(TEMP_ORG_ID, createDto);
        return ApiResponse.created(res);
    }

    // 출고 요청 상세
    @GetMapping("/api/outbound-orders/{id}")
    public ResponseEntity<ApiResponse<OrderDto>> detail(@PathVariable Long id) {
        OrderDto res = outboundOrderService.detail(TEMP_ORG_ID, id);
        return ApiResponse.ok(res);
    }

    // 출고 요청 상품 수량 수정
    @PatchMapping("/api/outbound-orders/{id}/lines/{lineId}")
    public ResponseEntity<ApiResponse<OrderDto>> changeQuantity(@PathVariable Long id, @PathVariable Long lineId,
                                                                @Valid @RequestBody OutboundOrderReq.ChangeQuantityDto changeQuantityDto) {
        OrderDto res = outboundOrderService.changeQuantity(TEMP_ORG_ID, id, lineId, changeQuantityDto);
        return ApiResponse.ok(res);
    }

    // 출고 요청 재고 확인 (조회 전용)
    @GetMapping("/api/outbound-orders/{id}/stock-check")
    public ResponseEntity<ApiResponse<OutboundOrderRes.StockCheckDto>> stockCheck(@PathVariable Long id) {
        OutboundOrderRes.StockCheckDto res = outboundOrderService.stockCheck(TEMP_ORG_ID, id);
        return ApiResponse.ok(res);
    }

    // 출고 요청 취소
    @PostMapping("/api/outbound-orders/{id}/cancel")
    public ResponseEntity<ApiResponse<OrderDto>> cancel(@PathVariable Long id) {
        OrderDto res = outboundOrderService.cancel(TEMP_ORG_ID, id);
        return ApiResponse.ok(res);
    }
}
