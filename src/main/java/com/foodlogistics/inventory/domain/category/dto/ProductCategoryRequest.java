package com.foodlogistics.inventory.domain.category.dto;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.inventory.domain.category.ProductCategory;
import com.foodlogistics.inventory.domain.category.ProductCategoryGroup;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public class ProductCategoryRequest {

    public record AddCategory(
            @NotNull(message = "대분류를 선택해 주세요.")
            ProductCategoryGroup categoryGroup,

            @NotBlank(message = "상세 카테고리 이름을 입력해 주세요.")
            String name
    ) {
        public ProductCategory toEntity(Organization organization, String normalizedName) {
            return ProductCategory.builder()
                    .organization(organization)
                    .categoryGroup(categoryGroup)
                    .name(normalizedName)
                    .build();
        }
    }

    public record UpdateCategory(
            @NotBlank(message = "상세 카테고리 이름을 입력해 주세요.")
            String name
    ) {}
}
