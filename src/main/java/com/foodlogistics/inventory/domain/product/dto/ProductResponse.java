package com.foodlogistics.inventory.domain.product.dto;

import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.category.ProductCategory;
import com.foodlogistics.inventory.domain.category.ProductCategoryGroup;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;

public class ProductResponse {

    public record AddProduct(
            Long id,
            String sku,
            String name,
            StorageType storageType,
            InventoryStatus status,
            ProductCategoryGroup categoryGroup,
            Long categoryId,
            String categoryName,
            int imminentDays,
            int minShippableDays
    ) {
        public static AddProduct from(Product product) {
            ProductCategory category = product.getCategory();

            return new AddProduct(
                    product.getId(),
                    product.getSku(),
                    product.getName(),
                    product.getStorageType(),
                    product.getStatus(),
                    product.getCategoryGroup(),
                    category == null ? null : category.getId(),
                    category == null ? null : category.getName(),
                    product.getImminentDays(),
                    product.getMinShippableDays()
            );
        }
    }

    public record ListProducts(
            Long id,
            String sku,
            String name,
            StorageType storageType,
            InventoryStatus status,
            ProductCategoryGroup categoryGroup,
            Long categoryId,
            String categoryName,
            int imminentDays,
            int minShippableDays

    ) {
        public static ListProducts from(Product product) {
            ProductCategory category = product.getCategory();
            return new ListProducts(
                    product.getId(),
                    product.getSku(),
                    product.getName(),
                    product.getStorageType(),
                    product.getStatus(),
                    product.getCategoryGroup(),
                    category == null ? null : category.getId(),
                    category == null ? null : category.getName(),
                    product.getImminentDays(),
                    product.getMinShippableDays()
            );
        }
    }

    public record UpdateProduct(
            String sku,
            String name,
            StorageType storageType,
            InventoryStatus status,
            ProductCategoryGroup categoryGroup,
            Long categoryId,
            String categoryName,
            int imminentDays,
            int minShippableDays
    ) {
        public static UpdateProduct from(Product product) {
            ProductCategory category = product.getCategory();

            return new UpdateProduct(
                    product.getSku(),
                    product.getName(),
                    product.getStorageType(),
                    product.getStatus(),
                    product.getCategoryGroup(),
                    category == null ? null : category.getId(),
                    category == null ? null : category.getName(),
                    product.getImminentDays(),
                    product.getMinShippableDays()
            );
        }
    }
}
