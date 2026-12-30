package com.foodlogistics.inventory.domain.inventoryBalance;

import org.springframework.data.domain.Pageable;
import org.springdoc.core.annotations.ParameterObject;
import com.foodlogistics.common.web.AllowedSort;
import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.inventoryBalance.dto.InventoryBalanceResponse;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequiredArgsConstructor
public class InventoryBalanceController {
    private final InventoryBalanceService inventoryBalanceService;

    @GetMapping("/api/inventory")
    public ResponseEntity<ApiResponse<PageResponse<InventoryBalanceResponse.ListItem>>> getInventoryBalances(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @ParameterObject @AllowedSort({}) Pageable pageable,
            @RequestParam(name = "status", required = false) InventoryBalanceFilter status
    ) {
        return ApiResponse.ok(
                inventoryBalanceService.getInventoryBalances(
                        jwtPrincipal.organizationId(), pageable.getPageNumber(), pageable.getPageSize(), status)
        );
    }

    @GetMapping("/api/inventory/lots/{lotNumber}")
    public ResponseEntity<ApiResponse<InventoryBalanceResponse.LotDetail>> getLotDetail(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @PathVariable("lotNumber") String lotNumber
    ) {
        return ApiResponse.ok(
                inventoryBalanceService.getLotDetail(
                        jwtPrincipal.organizationId(), lotNumber)
        );
    }

    @GetMapping("/api/inventory/expiring")
    public ResponseEntity<ApiResponse<PageResponse<InventoryBalanceResponse.ListItem>>> getExpiringInventory(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @ParameterObject @AllowedSort({}) Pageable pageable
    ) {
        return ApiResponse.ok(
                inventoryBalanceService.getExpiringInventory(
                        jwtPrincipal.organizationId(), pageable.getPageNumber(), pageable.getPageSize())
        );
    }

    // 보관 위치별 LOT 재고 조회
    @GetMapping("/api/inventory/locations/{locationId}")
    public ResponseEntity<ApiResponse<PageResponse<InventoryBalanceResponse.LocationInventoryItem>>> getInventoryByLocation(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @PathVariable("locationId") Long locationId,
            @RequestParam(name = "productId", required = false) Long productId,
            @RequestParam(name = "lotNumber", required = false) String lotNumber,
            @RequestParam(name = "expirationFrom", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate expirationFrom,
            @RequestParam(name = "expirationTo", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate expirationTo,
            @RequestParam(name = "storageType", required = false) StorageType storageType,
            @ParameterObject @AllowedSort({}) Pageable pageable
    ) {
        return ApiResponse.ok(
                inventoryBalanceService.getInventoryByLocation(
                        jwtPrincipal.organizationId(),
                        locationId,
                        productId,
                        lotNumber,
                        expirationFrom,
                        expirationTo,
                        storageType,
                        pageable.getPageNumber(), pageable.getPageSize()
                )
        );
    }
}
