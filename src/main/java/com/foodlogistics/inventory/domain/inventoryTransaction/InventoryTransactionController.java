package com.foodlogistics.inventory.domain.inventoryTransaction;

import org.springframework.data.domain.Pageable;
import org.springdoc.core.annotations.ParameterObject;
import com.foodlogistics.common.web.AllowedSort;
import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.inventoryTransaction.dto.InventoryTransactionResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class InventoryTransactionController {

    private final InventoryTransactionService inventoryTransactionService;

    @GetMapping("/api/inventory/transactions")
    public ResponseEntity<ApiResponse<PageResponse<InventoryTransactionResponse.ListItem>>> getInventoryTransactions(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @ParameterObject @AllowedSort({}) Pageable pageable
    ) {
        return ApiResponse.ok(
                inventoryTransactionService.getInventoryTransactions(
                        jwtPrincipal.organizationId(), pageable.getPageNumber(), pageable.getPageSize())
        );
    }
}
