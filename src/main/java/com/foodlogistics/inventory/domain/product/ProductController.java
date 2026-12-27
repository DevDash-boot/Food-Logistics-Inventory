package com.foodlogistics.inventory.domain.product;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.category.ProductCategoryGroup;
import com.foodlogistics.inventory.domain.product.dto.ProductRequest;
import com.foodlogistics.inventory.domain.product.dto.ProductResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class ProductController {

    private final ProductService productService;

    @PostMapping("/api/products")
    public ResponseEntity<ApiResponse<ProductResponse.AddProduct>> addProduct(@Valid @RequestBody ProductRequest.AddProduct addProduct,
                                        @AuthenticationPrincipal JwtPrincipal jwtPrincipal) {
        Product product = productService.addProduct(
                jwtPrincipal.organizationId() ,
                addProduct
        );

        return ApiResponse.created(ProductResponse.AddProduct.from(product));
    }

    @GetMapping("/api/products")
    public ResponseEntity<ApiResponse<PageResponse<ProductResponse.ListProducts>>> productList(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "sort", defaultValue = "ID") ProductSort sort,
            @RequestParam(name = "categoryGroup", required = false) ProductCategoryGroup categoryGroup,
            @RequestParam(name = "categoryId", required = false) Long categoryId
    ) {
        PageResponse<ProductResponse.ListProducts> listProducts = productService.getProduct(principal.organizationId(), page, sort, categoryGroup, categoryId);

        return ApiResponse.ok(listProducts);
    }

    @GetMapping("/api/products/{id}")
    public ResponseEntity<ApiResponse<ProductResponse.ListProducts>> productDetail(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id
    ) {
        ProductResponse.ListProducts detail = productService.getProductDetail(id, principal.organizationId());

        return ApiResponse.ok(detail);
    }

    @PatchMapping("/api/products/{id}")
    public ResponseEntity<ApiResponse<ProductResponse.UpdateProduct>> updateProduct(
            @PathVariable Long id,
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody ProductRequest.UpdateProduct updateProduct
    ) {
        ProductResponse.UpdateProduct response = productService.updateProduct(id, principal.organizationId(), updateProduct);

        return ApiResponse.ok(response);
    }

    @DeleteMapping("/api/products/{id}")
    public ResponseEntity<Void> deleteProduct(
            @PathVariable("id") Long id,
            @AuthenticationPrincipal JwtPrincipal principal
    ) {
        productService.deleteProduct(id, principal.organizationId());
        return ResponseEntity.noContent().build();
    }
}
