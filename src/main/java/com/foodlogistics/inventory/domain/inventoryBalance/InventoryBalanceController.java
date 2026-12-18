package com.foodlogistics.inventory.domain.inventoryBalance;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.inventoryBalance.dto.InventoryBalanceResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class InventoryBalanceController {
    private final InventoryBalanceService inventoryBalanceService;

    @GetMapping("/api/inventory")
    public ResponseEntity<ApiResponse<PageResponse<InventoryBalanceResponse.ListItem>>> getInventoryBalances(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "status", required = false) InventoryBalanceFilter status
    ) {
        return ApiResponse.ok(
                inventoryBalanceService.getInventoryBalances(
                        jwtPrincipal.organizationId(), page, status)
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
            @RequestParam(name = "page", defaultValue = "0") int page
    ) {
        return ApiResponse.ok(
                inventoryBalanceService.getExpiringInventory(
                        jwtPrincipal.organizationId(), page)
        );
    }
}
