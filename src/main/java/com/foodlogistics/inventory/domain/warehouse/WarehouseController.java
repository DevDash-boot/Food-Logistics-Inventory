package com.foodlogistics.inventory.domain.warehouse;

import org.springframework.data.domain.Pageable;
import org.springdoc.core.annotations.ParameterObject;
import com.foodlogistics.common.web.AllowedSort;
import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.warehouse.dto.WarehouseRequest;
import com.foodlogistics.inventory.domain.warehouse.dto.WarehouseResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class WarehouseController {
    private final WarehouseService warehouseService;

    @PostMapping("/api/warehouses")
    public ResponseEntity<ApiResponse<WarehouseResponse.AddWarehouse>> addWarehouse(
            @Valid @RequestBody WarehouseRequest.AddWarehouse addWarehouse,
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal
    ) {
        Warehouse warehouse = warehouseService.addWarehouse(
                jwtPrincipal.organizationId(),
                addWarehouse
        );

        return ApiResponse.created(WarehouseResponse.AddWarehouse.from(warehouse));
    }

    @GetMapping("/api/warehouses")
    public ResponseEntity<ApiResponse<PageResponse<WarehouseResponse.ListItem>>> getWarehouses(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @ParameterObject @AllowedSort({}) Pageable pageable
    ) {
        return ApiResponse.ok(warehouseService.getWarehouses(jwtPrincipal.organizationId(), pageable.getPageNumber(), pageable.getPageSize()));
    }

    @PatchMapping("/api/warehouses/{id}")
    public ResponseEntity<ApiResponse<WarehouseResponse.ListItem>> updateWarehouse(
            @PathVariable Long id,
            @Valid @RequestBody WarehouseRequest.UpdateWarehouse request,
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal
    ) {
        return ApiResponse.ok(warehouseService.updateWarehouse(id, jwtPrincipal.organizationId(), request));
    }

    @DeleteMapping("/api/warehouses/{id}")
    public ResponseEntity<Void> deleteWarehouse(
            @PathVariable("id") Long id,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        warehouseService.deleteWarehouse(id, principal.organizationId());
        return ResponseEntity.noContent().build();
    }
}
