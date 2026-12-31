package com.foodlogistics.returnquality.disposal;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.common.web.AllowedSort;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/inventory/disposal-requests")
public class InventoryDisposalRequestController {

    // 처리한 뒤의 응답은 detail로 다시 읽는다. 트랜잭션이 끝난 엔터티로는 지연 로딩을 할 수 없다.
    private final InventoryDisposalRequestService service;

    @PostMapping
    public ResponseEntity<ApiResponse<InventoryDisposalRequestRes>> create(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestHeader("Idempotency-Key") String requestKey,
            @Valid @RequestBody InventoryDisposalRequestCreateReq request
    ) {
        InventoryDisposalRequest result = service.createRequest(
                principal.organizationId(),
                principal.userId(),
                request.inventoryBalanceId(),
                requestKey,
                request.quantity(),
                request.reason(),
                InventoryDisposalRequestSource.MANUAL
        );

        return ApiResponse.created(service.detail(principal.organizationId(), result.getId()));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<InventoryDisposalRequestRes>>> search(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(required = false) InventoryDisposalRequestStatus status,
            @ParameterObject
            @AllowedSort({"id", "requestedAt", "status"})
            @PageableDefault(size = 20, sort = "requestedAt", direction = Sort.Direction.DESC)
            Pageable pageable
    ) {
        return ApiResponse.ok(service.search(
                principal.organizationId(),
                status,
                pageable
        ));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<InventoryDisposalRequestRes>> detail(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id
    ) {
        return ApiResponse.ok(service.detail(principal.organizationId(), id));
    }

    @PostMapping("/{id}/approve")
    public ResponseEntity<ApiResponse<InventoryDisposalRequestRes>> approve(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id
    ) {
        service.approve(principal.organizationId(), principal.userId(), id);

        return ApiResponse.ok(service.detail(principal.organizationId(), id));
    }

    @PostMapping("/{id}/reject")
    public ResponseEntity<ApiResponse<InventoryDisposalRequestRes>> reject(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody InventoryDisposalRequestRejectReq request
    ) {
        service.reject(
                principal.organizationId(),
                principal.userId(),
                id,
                request.reason()
        );

        return ApiResponse.ok(service.detail(principal.organizationId(), id));
    }

    @PostMapping("/{id}/process")
    public ResponseEntity<ApiResponse<InventoryDisposalRequestRes>> process(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody InventoryDisposalRequestProcessReq request
    ) {
        service.process(
                principal.organizationId(),
                principal.userId(),
                id,
                request.quantity()
        );

        return ApiResponse.ok(service.detail(principal.organizationId(), id));
    }
}