package com.foodlogistics.inventory.domain.category;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.inventory.domain.category.dto.ProductCategoryRequest;
import com.foodlogistics.inventory.domain.category.dto.ProductCategoryResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class ProductCategoryController {

    private final ProductCategoryService productCategoryService;

    @PostMapping("/api/product-categories")
    public ResponseEntity<ApiResponse<ProductCategoryResponse.AddCategory>> addCategory(
            @Valid @RequestBody ProductCategoryRequest.AddCategory request,
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal
    ) {
        ProductCategory category = productCategoryService.addCategory(jwtPrincipal.organizationId(), request);
        return ApiResponse.created(ProductCategoryResponse.AddCategory.from(category));
    }

    @GetMapping("/api/product-categories")
    public ResponseEntity<ApiResponse<List<ProductCategoryResponse.ListItem>>> getCategories(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @RequestParam(name = "categoryGroup") ProductCategoryGroup categoryGroup
    ) {
        return ApiResponse.ok(
                productCategoryService.getCategories(jwtPrincipal.organizationId(), categoryGroup)
        );
    }

    @PatchMapping("/api/product-categories/{id}")
    public ResponseEntity<ApiResponse<ProductCategoryResponse.ListItem>> updateCategory(
            @PathVariable("id") Long id,
            @Valid @RequestBody ProductCategoryRequest.UpdateCategory request,
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal
    ) {
        ProductCategory category =
                productCategoryService.updateCategory(id, jwtPrincipal.organizationId(), request);

        return ApiResponse.ok(ProductCategoryResponse.ListItem.from(category));
    }

    @DeleteMapping("/api/product-categories/{id}")
    public ResponseEntity<Void> deleteCategory(
            @PathVariable("id") Long id,
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal
    ) {
        productCategoryService.deleteCategory(id, jwtPrincipal.organizationId());
        return ResponseEntity.noContent().build();
    }
}
