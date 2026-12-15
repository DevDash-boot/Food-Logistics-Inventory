package com.foodlogistics.inventory.domain.product.dto;


import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.inventory.domain.category.ProductCategory;
import com.foodlogistics.inventory.domain.category.ProductCategoryGroup;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;


public class ProductRequest {

    public record AddProduct(
            @NotBlank(message = "상품코드를 입력해주세요.") String sku,
            @NotBlank(message = "상품명을 입력해주세요.") String name,
            @NotNull(message = "보관 유형을 선택해 주세요.") StorageType storageType,
            ProductCategoryGroup categoryGroup,
            @Positive(message = "카테고리 ID는 1 이상이여야합니다.") Long categoryId
    ) {
        public Product toEntity(
                Organization organization,
                String normalizedSku,
                ProductCategoryGroup resolvedGroup,
                ProductCategory resolvedCategory
        ) {
            return Product.builder()
                    .organization(organization)
                    .sku(normalizedSku)
                    .name(name)
                    .storageType(storageType)
                    .categoryGroup(resolvedGroup)
                    .category(resolvedCategory)
                    .build();
        }
    }

//    TODO - sku 관리자검토로 수정 생각중
    public record UpdateProduct(
            String name,
            InventoryStatus status,
            ProductCategoryGroup categoryGroup,
            @Positive(message = "카테고리 Id는 1 이상이여야 합니다.") Long categoryId
    ) {}
}
