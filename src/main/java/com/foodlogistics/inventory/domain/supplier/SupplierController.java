package com.foodlogistics.inventory.domain.supplier;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.supplier.dto.SupplierRequest;
import com.foodlogistics.inventory.domain.supplier.dto.SupplierResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class SupplierController {

    private final SupplierService supplierService;

    @PostMapping("/api/suppliers")
    public ResponseEntity<ApiResponse<SupplierResponse.AddSupplier>> addSupplier(
            @Valid @RequestBody SupplierRequest.AddSupplier addSupplier,
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal
            ) {
        Supplier supplier = supplierService.addSupplier(
                jwtPrincipal.organizationId(),
                addSupplier
        );

        return ApiResponse.created(SupplierResponse.AddSupplier.from(supplier));
    }

    @GetMapping("/api/suppliers")
    public ResponseEntity<ApiResponse<PageResponse<SupplierResponse.ListSuppliers>>> supplierList (
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "sort", defaultValue = "ID") SupplierSort sort
    ) {
        PageResponse<SupplierResponse.ListSuppliers> listSuppliers = supplierService.getSuppliers(jwtPrincipal.organizationId(), page, sort);

        return ApiResponse.ok(listSuppliers);
    }

    @PatchMapping("/api/suppliers/{id}")
    public ResponseEntity<ApiResponse<SupplierResponse.ListSuppliers>> updateSupplier(
            @PathVariable("id") Long supplierId,
            @Valid @RequestBody SupplierRequest.UpdateSupplier updateSupplier,
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal
    ) {
        Supplier supplier = supplierService.supplierUpdate(
                jwtPrincipal.organizationId(), supplierId, updateSupplier
        );

        return ApiResponse.ok(SupplierResponse.ListSuppliers.from(supplier));
    }

    @DeleteMapping("/api/suppliers/{id}")
    public ResponseEntity<Void> deleteSuppliers(
            @PathVariable("id") Long id,
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal
    ) {
        supplierService.deleteSupplier(jwtPrincipal.organizationId(), id);
        return ResponseEntity.noContent().build();
    }
}
