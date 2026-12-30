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
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;


public class ProductRequest {

    public record AddProduct(
            @NotBlank(message = "상품코드를 입력해주세요.")
            @Size(max = 50, message = "상품코드는 50자 이하여야 합니다.") String sku,
            @NotBlank(message = "상품명을 입력해주세요.")
            @Size(max = 100, message = "상품명은 100자 이하여야 합니다.") String name,
            @NotNull(message = "보관 유형을 선택해 주세요.") StorageType storageType,
            ProductCategoryGroup categoryGroup,
            @Positive(message = "카테고리 ID는 1 이상이여야합니다.") Long categoryId,

            @PositiveOrZero(message = "유통기한 임박 기준 일수는 0 이상이어야 합니다.")
            Integer imminentDays,

            @PositiveOrZero(message = "출고 허용 최소 잔여 일수는 0 이상이어야 합니다.")
            Integer minShippableDays
    ) {
        public Product toEntity(
                Organization organization,
                String normalizedSku,
                ProductCategoryGroup resolvedGroup,
                ProductCategory resolvedCategory
        ) {
            Product.ProductBuilder builder = Product.builder()
                    .organization(organization)
                    .sku(normalizedSku)
                    .name(name.strip())
                    .storageType(storageType)
                    .categoryGroup(resolvedGroup)
                    .category(resolvedCategory);

            if (imminentDays != null) {
                builder.imminentDays(imminentDays);
            }

            if (minShippableDays != null) {
                builder.minShippableDays(minShippableDays);
            }

            return builder.build();
        }
    }

    //    TODO - sku 관리자검토로 수정 생각중
    public record UpdateProduct(
            @Size(max = 100, message = "상품명은 100자 이하여야 합니다.") String name,
            InventoryStatus status,
            ProductCategoryGroup categoryGroup,

            @Positive(message = "카테고리 ID는 1 이상이어야 합니다.")
            Long categoryId,

//            음수 불가능
            @PositiveOrZero(message = "유통기한 임박 기준 일수는 0 이상이어야 합니다.")
            Integer imminentDays,

//            음수 불가능
            @PositiveOrZero(message = "출고 허용 최소 잔여 일수는 0 이상이어야 합니다.")
            Integer minShippableDays
    ) {
    }
}
