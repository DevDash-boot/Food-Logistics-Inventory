package com.foodlogistics.inventory.domain.storageLocation.dto;

import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;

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

    // 보관 위치 조건별 검색 응답
    public record SearchItem(
            Long id,
            Long warehouseId,
            String warehouseCode,
            String warehouseName,
            String code,
            StorageType storageType,
            int capacity,
            int usedCapacity,
            int remainingCapacity,
            InventoryStatus status
    ) {
        public static SearchItem from(StorageLocation location) {

            Warehouse warehouse = location.getWarehouse();

            return new SearchItem(
                    location.getId(),
                    warehouse.getId(),
                    warehouse.getCode(),
                    warehouse.getName(),
                    location.getCode(),
                    location.getStorageType(),
                    location.getCapacity(),
                    location.getUsedCapacity(),
                    location.getCapacity() - location.getUsedCapacity(),
                    location.getStatus()
            );
        }
    }
}
