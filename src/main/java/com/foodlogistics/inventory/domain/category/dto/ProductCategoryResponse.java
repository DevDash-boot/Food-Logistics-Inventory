package com.foodlogistics.inventory.domain.category.dto;

import com.foodlogistics.inventory.domain.category.ProductCategory;
import com.foodlogistics.inventory.domain.category.ProductCategoryGroup;

public class ProductCategoryResponse {

    public record AddCategory(Long id, ProductCategoryGroup categoryGroup, String name) {

        public static AddCategory from(ProductCategory category) {
            return new AddCategory(category.getId(), category.getCategoryGroup(), category.getName());
        }
    }

    public record ListItem(Long id, ProductCategoryGroup categoryGroup, String name) {
        public static ListItem from(ProductCategory category) {
            return new ListItem(
                    category.getId(),
                    category.getCategoryGroup(),
                    category.getName()
            );
        }
    }
}
