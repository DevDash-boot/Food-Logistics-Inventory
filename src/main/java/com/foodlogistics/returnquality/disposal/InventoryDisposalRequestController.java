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

        return ApiResponse.created(InventoryDisposalRequestRes.from(result));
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
        InventoryDisposalRequest result =
                service.approve(principal.organizationId(), principal.userId(), id);

        return ApiResponse.ok(InventoryDisposalRequestRes.from(result));
    }

    @PostMapping("/{id}/reject")
    public ResponseEntity<ApiResponse<InventoryDisposalRequestRes>> reject(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody InventoryDisposalRequestRejectReq request
    ) {
        InventoryDisposalRequest result = service.reject(
                principal.organizationId(),
                principal.userId(),
                id,
                request.reason()
        );

        return ApiResponse.ok(InventoryDisposalRequestRes.from(result));
    }

    @PostMapping("/{id}/process")
    public ResponseEntity<ApiResponse<InventoryDisposalRequestRes>> process(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody InventoryDisposalRequestProcessReq request
    ) {
        InventoryDisposalRequest result = service.process(
                principal.organizationId(),
                principal.userId(),
                id,
                request.quantity()
        );

        return ApiResponse.ok(InventoryDisposalRequestRes.from(result));
    }
}