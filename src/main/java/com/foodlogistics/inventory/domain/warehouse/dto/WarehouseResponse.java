package com.foodlogistics.inventory.domain.warehouse.dto;

import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;

public class WarehouseResponse {

    public record AddWarehouse(
            Long id,
            String code,
            String name,
            InventoryStatus status
    ) {
        public static AddWarehouse from(Warehouse warehouse) {
            return new AddWarehouse(
                    warehouse.getId(),
                    warehouse.getCode(),
                    warehouse.getName(),
                    warehouse.getStatus()
            );
        }
    }

    public record ListItem(
            Long id,
            String code,
            String name,
            InventoryStatus status
    ) {
        public static ListItem from(Warehouse warehouse) {
            return new ListItem(
                    warehouse.getId(),
                    warehouse.getCode(),
                    warehouse.getName(),
                    warehouse.getStatus()
            );
        }
    }
}
