package com.foodlogistics.inventory.domain.storageLocation;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.storageLocation.dto.StorageLocationRequest;
import com.foodlogistics.inventory.domain.storageLocation.dto.StorageLocationResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import com.foodlogistics.common.web.AllowedSort;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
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
            @ParameterObject @AllowedSort({"code", "id", "storageType", "capacity"}) Pageable pageable
    ) {
        // 정렬을 보내지 않으면 코드순 (AllowedSort는 기본 정렬을 만들지 않는다)
        Pageable sorted = pageable.getSort().isSorted()
                ? pageable
                : PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by("code"));
        return ApiResponse.ok(
                storageLocationService.getStorageLocation(
                        jwtPrincipal.organizationId(), warehouseId, sorted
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
