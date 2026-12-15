package com.foodlogistics.inventory.domain.category;

import com.foodlogistics.account.organization.Organization;
import jakarta.persistence.*;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@NoArgsConstructor
@Getter
@Table(
        name = "product_category",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_product_category_organization_group_name",
                columnNames = {"organization_id", "category_group", "name"}
        )
)
public class ProductCategory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @Enumerated(EnumType.STRING)
    @Column(name = "category_group", nullable = false)
    private ProductCategoryGroup categoryGroup;

    @Column(nullable = false, length = 255)
    private String name;

    @Builder
    private ProductCategory(
            Organization organization,
            ProductCategoryGroup categoryGroup,
            String name
    ) {
        this.organization = organization;
        this.categoryGroup = categoryGroup;
        this.name = name;
    }

    public void changeName(String name) {
        this.name = name;
    }
}
