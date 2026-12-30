package com.foodlogistics.returnquality.disposal;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record InventoryDisposalRequestRes(
        Long id,
        Long inventoryBalanceId,
        Long inventoryLotId,
        String productName,
        String lotNumber,
        LocalDate expirationDate,
        String warehouseName,
        String locationCode,
        InventoryDisposalRequestSource source,
        InventoryDisposalRequestStatus status,
        int requestedQuantity,
        int disposedQuantity,
        String reason,
        Long requestedById,
        String requestedByName,
        Long decidedById,
        String decidedByName,
        String rejectionReason,
        LocalDateTime requestedAt,
        LocalDateTime decidedAt,
        LocalDateTime completedAt
) {
    public static InventoryDisposalRequestRes from(InventoryDisposalRequest request) {
        var balance = request.getInventoryBalance();

        return new InventoryDisposalRequestRes(
                request.getId(),
                balance.getId(),
                balance.getInventoryLot().getId(),
                balance.getInventoryLot().getProduct().getName(),
                balance.getInventoryLot().getLotNumber(),
                balance.getInventoryLot().getExpirationDate(),
                balance.getStorageLocation().getWarehouse().getName(),
                balance.getStorageLocation().getCode(),
                request.getSource(),
                request.getStatus(),
                request.getRequestedQuantity(),
                request.getDisposedQuantity(),
                request.getReason(),
                request.getRequestedBy() == null ? null : request.getRequestedBy().getId(),
                request.getRequestedBy() == null ? null : request.getRequestedBy().getName(),
                request.getDecidedBy() == null ? null : request.getDecidedBy().getId(),
                request.getDecidedBy() == null ? null : request.getDecidedBy().getName(),
                request.getRejectionReason(),
                request.getRequestedAt(),
                request.getDecidedAt(),
                request.getCompletedAt()
        );
    }
}