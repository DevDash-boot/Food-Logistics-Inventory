package com.foodlogistics.inventory.domain.product;

import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.category.ProductCategory;
import com.foodlogistics.inventory.domain.category.ProductCategoryGroup;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Getter
@Table(
        name = "product",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_product_organization_sku",
                columnNames = {"organization_id", "sku"}
        )
)
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id; // 입고·출고·반품 상세와 LOT가 참조하는 DB 식별자

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @Column(nullable = false, length = 255)
    private String sku; // 	재고의 종류. 상품코드

    @Column(nullable = false, length = 255)
    private String name; // 상품 표시명

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, name = "storage_type")
    private StorageType storageType; // 상품이 요구하는 보관 조건

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private InventoryStatus status = InventoryStatus.INACTIVE; // 신규 입고·출고에 사용할 수 있는지 나타냄

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "category_group", nullable = false)
    private ProductCategoryGroup categoryGroup = ProductCategoryGroup.UNCATEGORIZED;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_category_id")
    private ProductCategory category;

    public void changeCategory(ProductCategoryGroup categoryGroup, ProductCategory category) {
        this.categoryGroup = categoryGroup;
        this.category = category;
    }

    public void changeName(String name) {
        this.name = name;
    }

    public void changeStatus(InventoryStatus status) {
        this.status = status;
    }
}
