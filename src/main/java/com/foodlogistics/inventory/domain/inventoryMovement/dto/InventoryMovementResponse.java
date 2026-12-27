package com.foodlogistics.inventory.domain.inventoryMovement.dto;

import com.foodlogistics.account.user.User;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryMovement.InventoryMovement;
import com.foodlogistics.inventory.domain.inventoryMovement.InventoryMovementStatus;
import com.foodlogistics.inventory.domain.inventoryMovement.MovementCancelReason;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;

import java.time.LocalDateTime;

public class InventoryMovementResponse {

    public record AddMovement(
            Long id,
            Long inventoryLotId,
            Long fromLocationId,
            Long toLocationId,
            int quantity,
            String reason,
            InventoryMovementStatus status,
            Long requestedById,
            LocalDateTime requestedAt
    ) {
        public static AddMovement from(InventoryMovement movement) {
            return new AddMovement(
                    movement.getId(),
                    movement.getInventoryLot().getId(),
                    movement.getFromLocation().getId(),
                    movement.getToLocation().getId(),
                    movement.getQuantity(),
                    movement.getReason(),
                    movement.getStatus(),
                    movement.getRequestedBy().getId(),
                    movement.getRequestedAt()
            );
        }
    }

    // 이동 상태 변경 결과
    public record MovementResult(
            Long id,
            Long inventoryLotId,
            Long fromLocationId,
            Long toLocationId,
            int quantity,
            InventoryMovementStatus status,
            MovementCancelReason cancelReason,
            Long startedById,
            Long completedById,
            Long cancelledById,
            LocalDateTime startedAt,
            LocalDateTime completedAt,
            LocalDateTime cancelledAt
    ) {
        public static MovementResult from(InventoryMovement movement) {
            return new MovementResult(
                    movement.getId(),
                    movement.getInventoryLot().getId(),
                    movement.getFromLocation().getId(),
                    movement.getToLocation().getId(),
                    movement.getQuantity(),
                    movement.getStatus(),
                    movement.getCancelReason(),
                    movement.getStartedBy() != null
                            ? movement.getStartedBy().getId() : null,
                    movement.getCompletedBy() != null
                            ? movement.getCompletedBy().getId() : null,
                    movement.getCancelledBy() != null
                            ? movement.getCancelledBy().getId() : null,
                    movement.getStartedAt(),
                    movement.getCompletedAt(),
                    movement.getCancelledAt()
            );
        }
    }

    // 재고 이동 이력 조회 응답
    public record HistoryItem(
            Long id,
            Long inventoryLotId,
            Long productId,
            String sku,
            String productName,
            String lotNumber,
            Long warehouseId,
            String warehouseName,
            Long fromLocationId,
            String fromLocationCode,
            Long toLocationId,
            String toLocationCode,
            int quantity,
            String reason,
            InventoryMovementStatus status,
            MovementCancelReason cancelReason,
            Long requestedById,
            String requestedByName,
            Long startedById,
            String startedByName,
            Long completedById,
            String completedByName,
            Long cancelledById,
            String cancelledByName,
            LocalDateTime requestedAt,
            LocalDateTime startedAt,
            LocalDateTime completedAt,
            LocalDateTime cancelledAt
    ) {
        public static HistoryItem from(InventoryMovement movement) {

            // 1. LOT 및 상품 정보
            InventoryLot lot = movement.getInventoryLot();
            Product product = lot.getProduct();

            // 2. 출발지 및 도착지 정보
            StorageLocation fromLocation = movement.getFromLocation();
            StorageLocation toLocation = movement.getToLocation();

            // 3. 이동 작업 처리자 정보
            User requestedBy = movement.getRequestedBy();
            User startedBy = movement.getStartedBy();
            User completedBy = movement.getCompletedBy();
            User cancelledBy = movement.getCancelledBy();

            // 4. 이동 이력 응답 반환
            return new HistoryItem(
                    movement.getId(),
                    lot.getId(),
                    product.getId(),
                    product.getSku(),
                    product.getName(),
                    lot.getLotNumber(),
                    fromLocation.getWarehouse().getId(),
                    fromLocation.getWarehouse().getName(),
                    fromLocation.getId(),
                    fromLocation.getCode(),
                    toLocation.getId(),
                    toLocation.getCode(),
                    movement.getQuantity(),
                    movement.getReason(),
                    movement.getStatus(),
                    movement.getCancelReason(),
                    requestedBy.getId(),
                    requestedBy.getName(),
                    startedBy != null ? startedBy.getId() : null,
                    startedBy != null ? startedBy.getName() : null,
                    completedBy != null ? completedBy.getId() : null,
                    completedBy != null ? completedBy.getName() : null,
                    cancelledBy != null ? cancelledBy.getId() : null,
                    cancelledBy != null ? cancelledBy.getName() : null,
                    movement.getRequestedAt(),
                    movement.getStartedAt(),
                    movement.getCompletedAt(),
                    movement.getCancelledAt()
            );
        }
    }
}