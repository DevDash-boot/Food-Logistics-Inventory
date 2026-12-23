package com.foodlogistics.inventory.domain.inventoryAdjustment.dto;

import com.foodlogistics.inventory.domain.inventoryAdjustment.AdjustmentReasonType;
import com.foodlogistics.inventory.domain.inventoryAdjustment.InventoryAdjustment;
import com.foodlogistics.inventory.domain.stocktake.StocktakeStatus;

public class InventoryAdjustmentResponse {

    public record AddAdjustment(
            Long id,
            Long stocktakeId,
            Long stocktakeLineId,
            Long inventoryBalanceId,
            int quantityDelta,
            int adjustedQuantity,
            int remainingQuantity,
            AdjustmentReasonType reasonType,
            String reason,
            Long approverId,
            StocktakeStatus status
    ) {
        public static AddAdjustment from(InventoryAdjustment adjustment) {

            var line = adjustment.getStocktakeLine();
            var stocktake = line.getStocktake();

            return new AddAdjustment(
                    adjustment.getId(),
                    stocktake.getId(),
                    line.getId(),
                    line.getInventoryBalance().getId(),
                    adjustment.getQuantityDelta(),
                    line.getAdjustedQuantity(),
                    line.getRemainingQuantity(),
                    adjustment.getReasonType(),
                    adjustment.getReason(),
                    adjustment.getApprover().getId(),
                    stocktake.getStatus()
            );
        }
    }
}