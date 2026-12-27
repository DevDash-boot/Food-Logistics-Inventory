package com.foodlogistics.inventory.domain.inventoryTransaction.dto;

import com.foodlogistics.account.user.User;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransaction;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionType;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;

import java.time.LocalDateTime;

public class InventoryTransactionResponse {

    public record ListItem(
            Long id,
            Long inventoryBalanceId,
            String sku,
            String productName,
            String lotNumber,
            String warehouseName,
            String locationCode,
            InventoryTransactionType type,
            int availableDelta,
            int allocatedDelta,
            int quarantinedDelta,
            String referenceType,
            Long referenceId,
            Long createdById,
            String createdByName,
            LocalDateTime createdAt
    ) {
        public static ListItem from(InventoryTransaction transaction) {
            InventoryBalance balance= transaction.getInventoryBalance();

            InventoryLot lot = balance.getInventoryLot();
            Product product = lot.getProduct();

            StorageLocation location = balance.getStorageLocation();
            Warehouse warehouse = location.getWarehouse();

            User createdBy = transaction.getCreatedBy();

            return new ListItem(
                    transaction.getId(),
                    balance.getId(),
                    product.getSku(),
                    product.getName(),
                    lot.getLotNumber(),
                    warehouse.getName(),
                    location.getCode(),
                    transaction.getType(),
                    transaction.getAvailableDelta(),
                    transaction.getAllocatedDelta(),
                    transaction.getQuarantinedDelta(),
                    transaction.getReferenceType(),
                    transaction.getReferenceId(),
                    createdBy.getId(),
                    createdBy.getName(),
                    transaction.getCreatedAt()
            );
        }
    }
}
