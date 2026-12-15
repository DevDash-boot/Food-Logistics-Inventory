package com.foodlogistics.inventory.domain.StorageLocation.dto;

import com.foodlogistics.inventory.domain.StorageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.StorageLocation.StorageType;

public class StorageLocationResponse {

    public record AddStorageLocation(
            Long id,
            Long warehouseId,
            String code,
            StorageType storageType,
            int capacity,
            int usedCapacity,
            boolean active
    ) {
        public static AddStorageLocation from(StorageLocation storageLocation) {
            return new AddStorageLocation(
                    storageLocation.getId(),
                    storageLocation.getWarehouse().getId(),
                    storageLocation.getCode(),
                    storageLocation.getStorageType(),
                    storageLocation.getCapacity(),
                    storageLocation.getUsedCapacity(),
                    storageLocation.isActive()
            );
        }
    }

    public record ListItem(
            Long id,
            Long warehouseId,
            String code,
            StorageType storageType,
            int capacity,
            int usedCapacity,
            boolean active
    ) {
        public static ListItem from(StorageLocation location, Long warehouseId) {
            return new ListItem(
                    location.getId(),
                    warehouseId,
                    location.getCode(),
                    location.getStorageType(),
                    location.getCapacity(),
                    location.getUsedCapacity(),
                    location.isActive()
            );
        }
    }
}
