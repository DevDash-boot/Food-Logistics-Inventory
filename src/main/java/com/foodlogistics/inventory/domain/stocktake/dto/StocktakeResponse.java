package com.foodlogistics.inventory.domain.stocktake.dto;

import com.foodlogistics.inventory.domain.stocktake.Stocktake;
import com.foodlogistics.inventory.domain.stocktake.StocktakeLine;
import com.foodlogistics.inventory.domain.stocktake.StocktakeStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public class StocktakeResponse {
    public record AddStocktake(
            Long id,
            Long warehouseId,
            String warehouseName,
            StocktakeStatus status,
            LocalDateTime startedAt
    ) {
        public static AddStocktake from(Stocktake stocktake) {
            return new AddStocktake(
                    stocktake.getId(),
                    stocktake.getWarehouse().getId(),
                    stocktake.getWarehouse().getName(),
                    stocktake.getStatus(),
                    stocktake.getStartedAt()
            );
        }
    }

    public record ListItem(
            Long id,
            Long warehouseId,
            String warehouseName,
            StocktakeStatus status,
            LocalDateTime startedAt,
            LocalDateTime completedAt
    ) {
        public static ListItem from(Stocktake stocktake) {
            return new ListItem(
                    stocktake.getId(),
                    stocktake.getWarehouse().getId(),
                    stocktake.getWarehouse().getName(),
                    stocktake.getStatus(),
                    stocktake.getStartedAt(),
                    stocktake.getCompletedAt()
            );
        }
    }

    // 개별 재고 실사 결과
    public record LineItem(
            Long stocktakeLineId,
            Long inventoryBalanceId,
            Long productId,
            String sku,
            String productName,
            Long inventoryLotId,
            String lotNumber,
            LocalDate expirationDate,
            Long storageLocationId,
            String locationCode,
            int systemQuantity,
            Integer countedQuantity,
            int adjustedQuantity,
            Integer remainingQuantity
    ) {
        public static LineItem from(StocktakeLine line) {

            var balance = line.getInventoryBalance();
            var lot = balance.getInventoryLot();
            var product = lot.getProduct();
            var location = balance.getStorageLocation();

            return new LineItem(
                    line.getId(),
                    balance.getId(),
                    product.getId(),
                    product.getSku(),
                    product.getName(),
                    lot.getId(),
                    lot.getLotNumber(),
                    lot.getExpirationDate(),
                    location.getId(),
                    location.getCode(),
                    line.getSystemQuantity(),
                    line.getCountedQuantity(),
                    line.getAdjustedQuantity(),
                    line.getCountedQuantity() == null
                            ? null
                            : line.getRemainingQuantity()
            );
        }
    }

    // 실사 기본 정보 및 개별 재고 조사 결과
    public record Detail(
            Long id,
            Long warehouseId,
            String warehouseName,
            StocktakeStatus status,
            LocalDateTime startedAt,
            LocalDateTime completedAt,
            List<LineItem> lines
    ) {
        public static Detail from(
                Stocktake stocktake,
                List<StocktakeLine> stocktakeLines
        ) {
            return new Detail(
                    stocktake.getId(),
                    stocktake.getWarehouse().getId(),
                    stocktake.getWarehouse().getName(),
                    stocktake.getStatus(),
                    stocktake.getStartedAt(),
                    stocktake.getCompletedAt(),
                    stocktakeLines.stream()
                            .map(LineItem::from)
                            .toList()
            );
        }
    }
}
