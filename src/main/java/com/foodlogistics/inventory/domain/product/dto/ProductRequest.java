package com.foodlogistics.inventory.domain.product.dto;


import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.StorageType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;


public class ProductRequest {

    public record AddProduct(
            @NotBlank(message = "상품코드를 입력해주세요.") String sku,
            @NotBlank(message = "상품명을 입력해주세요.") String name,
            @NotNull(message = "보관 유형을 선택해 주세요.") StorageType storageType) {
        public Product toEntity(Organization organization, String normalizedSku) {
            return Product.builder()
                    .sku(normalizedSku)
                    .name(name)
                    .storageType(storageType.FROZEN) // TODO - 임시조치
                    .organization(organization)
                    .build();
        }
    }

//    TODO - sku 관리자검토로 수정 생각중
    public record UpdateProduct(
            String name,
            Boolean active
    ) {}
}
