package com.foodlogistics.inventory.domain.storageLocation;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.storageLocation.dto.StorageLocationRequest;
import com.foodlogistics.inventory.domain.storageLocation.dto.StorageLocationResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class StorageLocationController {

    private final StorageLocationService storageLocationService;

    @PostMapping("/api/warehouses/{id}/locations")
    public ResponseEntity<ApiResponse<StorageLocationResponse.AddStorageLocation>> addStorageLocation(
            @PathVariable("id") Long warehouseId,
            @Valid @RequestBody StorageLocationRequest.AddStorageLocation addStorageLocation,
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal
    ) {
        StorageLocation location = storageLocationService.addStorageLocation(
                jwtPrincipal.organizationId(), warehouseId, addStorageLocation
        );

        return ApiResponse.created(StorageLocationResponse.AddStorageLocation.from(location));
    }

    @GetMapping("/api/warehouses/{id}/locations")
    public ResponseEntity<ApiResponse<PageResponse<StorageLocationResponse.ListItem>>> storageLocationList(
            @PathVariable("id") Long warehouseId,
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @PageableDefault(size = 20, sort = "code") Pageable pageable
    ) {
        return ApiResponse.ok(
                storageLocationService.getStorageLocation(
                        jwtPrincipal.organizationId(), warehouseId, pageable
                )
        );
    }

    @PatchMapping("/api/storage-locations/{locationId}")
    public ResponseEntity<ApiResponse<StorageLocationResponse.ListItem>> updateStorageLocation(
            @PathVariable("locationId") Long locationId,
            @RequestParam("warehouseId") Long warehouseId,
            @Valid @RequestBody StorageLocationRequest.UpdateStorageLocation request,
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal
    ) {
        StorageLocation storageLocation = storageLocationService.updateStorageLocation(
                jwtPrincipal.organizationId(), warehouseId, locationId, request
        );

        return ApiResponse.ok(StorageLocationResponse.ListItem.from(storageLocation, warehouseId));

    }

    @DeleteMapping("/api/storage-locations/{id}")
    public ResponseEntity<Void> deleteStorageLocation(
            @PathVariable("id") Long id,
            @RequestParam("warehouseId") Long warehouseId,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        storageLocationService.deleteStorageLocation(principal.organizationId(), warehouseId, id);
        return ResponseEntity.noContent().build();
    }
}
