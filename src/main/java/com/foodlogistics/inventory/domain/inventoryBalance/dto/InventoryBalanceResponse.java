package com.foodlogistics.inventory.domain.inventoryBalance.dto;

import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;

import java.time.LocalDate;
import java.util.List;

public class InventoryBalanceResponse {

    public record ListItem(
            Long id,
            String sku,
            String productName,
            String lotNumber,
            LocalDate expirationDate,
            String warehouseName,
            String locationCode,
            int availableQuantity,
            int allocatedQuantity,
            int quarantinedQuantity,
            long totalQuantity
    ) {
        public static ListItem from(InventoryBalance balance) {

            InventoryLot lot = balance.getInventoryLot();
            Product product = lot.getProduct();

            StorageLocation location = balance.getStorageLocation();
            Warehouse warehouse = location.getWarehouse();

            return new ListItem(
                    balance.getId(),
                    product.getSku(),
                    product.getName(),
                    lot.getLotNumber(),
                    lot.getExpirationDate(),
                    warehouse.getName(),
                    location.getCode(),
                    balance.getAvailableQuantity(),
                    balance.getAllocatedQuantity(),
                    balance.getQuarantinedQuantity(),
                    (long) balance.getAvailableQuantity()
                            + balance.getAllocatedQuantity()
                            + balance.getQuarantinedQuantity()
            );
        }
    }

    public record LocationItem(
            Long inventoryBalanceId,
            String warehouseName,
            String locationCode,
            int availableQuantity,
            int allocatedQuantity,
            int quarantinedQuantity,
            long totalQuantity
    ){
        public static LocationItem from(InventoryBalance balance) {

            StorageLocation location = balance.getStorageLocation();
            Warehouse warehouse = location.getWarehouse();

            return new LocationItem(
                    balance.getId(),
                    warehouse.getName(),
                    location.getCode(),
                    balance.getAvailableQuantity(),
                    balance.getAllocatedQuantity(),
                    balance.getQuarantinedQuantity(),
                    (long) balance.getAvailableQuantity()
                            + balance.getAllocatedQuantity()
                            + balance.getQuarantinedQuantity()
            );
        }
    }

    public record LotDetail(
            Long lotId,
            String lotNumber,
            String sku,
            String productName,
            LocalDate manufacturedDate,
            LocalDate expirationDate,
            long availableQuantity,
            long allocatedQuantity,
            long quarantinedQuantity,
            long totalQuantity,
            List<LocationItem> locations
    ) {
        public static LotDetail from(
                InventoryLot lot,
                long availableQuantity,
                long allocatedQuantity,
                long quarantinedQuantity,
                List<LocationItem> locations
        ) {
            Product product = lot.getProduct();

            return new LotDetail(
                    lot.getId(),
                    lot.getLotNumber(),
                    product.getSku(),
                    product.getName(),
                    lot.getManufacturedDate(),
                    lot.getExpirationDate(),
                    availableQuantity,
                    allocatedQuantity,
                    quarantinedQuantity,
                    availableQuantity + allocatedQuantity + quarantinedQuantity,
                    locations
            );
        }
    }

    // 보관 위치별 LOT 재고 조회 응답
    public record LocationInventoryItem(
            Long inventoryBalanceId,
            Long inventoryLotId,
            Long productId,
            String sku,
            String productName,
            String lotNumber,
            LocalDate expirationDate,
            StorageType storageType,
            Long warehouseId,
            String warehouseName,
            Long locationId,
            String locationCode,
            int availableQuantity,
            int allocatedQuantity,
            int quarantinedQuantity,
            long totalQuantity
    ) {
        public static LocationInventoryItem from(InventoryBalance balance) {

            InventoryLot lot = balance.getInventoryLot();
            Product product = lot.getProduct();

            StorageLocation location = balance.getStorageLocation();
            Warehouse warehouse = location.getWarehouse();

            return new LocationInventoryItem(
                    balance.getId(),
                    lot.getId(),
                    product.getId(),
                    product.getSku(),
                    product.getName(),
                    lot.getLotNumber(),
                    lot.getExpirationDate(),
                    product.getStorageType(),
                    warehouse.getId(),
                    warehouse.getName(),
                    location.getId(),
                    location.getCode(),
                    balance.getAvailableQuantity(),
                    balance.getAllocatedQuantity(),
                    balance.getQuarantinedQuantity(),
                    (long) balance.getAvailableQuantity()
                            + balance.getAllocatedQuantity()
                            + balance.getQuarantinedQuantity()
            );
        }
    }
}
