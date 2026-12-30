package com.foodlogistics.returnquality.returnorder;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.returnquality.disposal.ReturnDisposalReq;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import com.foodlogistics.common.web.AllowedSort;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import org.springframework.data.domain.Pageable;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/returns")
public class ReturnOrderController {

    private final ReturnOrderService returnOrderService;

    @PostMapping
    public ResponseEntity<ApiResponse<ReturnOrderRes>> create(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody ReturnOrderReq request) {
        ReturnOrder returnOrder = returnOrderService.register(
                principal.organizationId(),
                principal.userId(),
                request
        );
        return ApiResponse.created(new ReturnOrderRes(returnOrder));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<ReturnOrderRes>>> search(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(required = false) ReturnOrderStatus status,
            @RequestParam(required = false) Long outboundOrderId,
            @ParameterObject @AllowedSort({"id", "status"}) Pageable pageable) {
        PageResponse<ReturnOrderRes> result = returnOrderService.search(principal.organizationId(), status, outboundOrderId, pageable);
        return ApiResponse.ok(result);
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<ReturnOrderRes>> detail(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id) {
        ReturnOrderRes result = returnOrderService.detail(principal.organizationId(), id);
        return ApiResponse.ok(result);
    }

    @PostMapping("/{id}/inspection")
    public ResponseEntity<ApiResponse<ReturnOrderRes.InspectionRes>> inspection(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody ReturnInspectionReq request) {
        ReturnInspection inspection = returnOrderService.inspection(principal.organizationId(), principal.userId(), id, request);
        return ApiResponse.created(new ReturnOrderRes.InspectionRes(inspection));
    }

    @PostMapping("/{id}/restock")
    public ResponseEntity<ApiResponse<ReturnOrderRes>> restock(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @RequestHeader("Idempotency-Key") String requestKey,
            @Valid @RequestBody ReturnRestockReq request

    ) {
        ReturnOrderRes result = returnOrderService.restock(
                principal.organizationId(),
                principal.userId(),
                id,
                requestKey,
                request
        );
        return ApiResponse.ok(result);
    }

    @PostMapping("/{id}/dispose")
    public ResponseEntity<ApiResponse<ReturnOrderRes>> dispose(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @RequestHeader("Idempotency-Key") String requestKey,
            @Valid @RequestBody ReturnDisposalReq request
    ) {
        ReturnOrderRes result = returnOrderService.dispose(
                principal.organizationId(),
                principal.userId(),
                id,
                requestKey,
                request
        );
        return ApiResponse.ok(result);
    }

    @PostMapping("/{id}/quarantine")
    public ResponseEntity<ApiResponse<ReturnOrderRes>> quarantine(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @RequestHeader("Idempotency-Key") String requestKey,
            @Valid @RequestBody ReturnQuarantineReq request
    ) {
        ReturnOrderRes result = returnOrderService.quarantine(
                principal.organizationId(),
                principal.userId(),
                id,
                requestKey,
                request
        );
        return ApiResponse.ok(result);
    }

    @PostMapping("/{id}/dispose-quarantine")
    public ResponseEntity<ApiResponse<ReturnOrderRes>> disposeQuarantine(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @RequestHeader("Idempotency-Key") String requestKey,
            @Valid @RequestBody ReturnQuarantineReq request
    ) {
        return ApiResponse.ok(returnOrderService.disposeQuarantine(
                principal.organizationId(), principal.userId(), id, requestKey, request));
    }
}
