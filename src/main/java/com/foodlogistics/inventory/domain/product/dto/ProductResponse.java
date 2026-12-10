package com.foodlogistics.inventory.domain.product.dto;

import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.StorageType;

public class ProductResponse {

    public record ListProducts(
            Long id,
            String sku,
            String name,
            StorageType storageType,
            boolean active
    ) {
        public static ListProducts from(Product product) {
            return new ListProducts(
                    product.getId(),
                    product.getSku(),
                    product.getName(),
                    product.getStorageType(),
                    product.isActive()
            );
        }
    }

    public record UpdateProduct(
            String sku,
            String name,
            StorageType storageType,
            boolean active
    ) {}
}
