package com.foodlogistics.inbound.putaway;

import com.foodlogistics.inbound.inbound_order.InboundOrder;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public class PutawayRes {

    // 적치 작업 목록 조회
    public record PutawayListRes(
            Long taskId ,
            Long inboundOrderId ,
            Long productId ,
            String productName ,
            String lotNumber ,
            StorageType storageType ,
            int plannedQuantity , // 최초 적치 수량.
            int completedQuantity , // 적치 완료한 수량.
            int remainingQuantity , // 적치해야할 잔여 수량.
            String assigneeName ,
            PutawayStatus status ,
            LocalDateTime createdAt) {}

    // 적치 작업 상세 조회
    public record PutawayDetailRes(
            Long taskId ,
            Long inboundOrderId ,
            Long productId ,
            String productName ,
            Long lotId ,
            String lotNumber ,
            LocalDate manufacturedDate ,
            LocalDate expirationDate ,
            StorageType storageType ,
            int plannedQuantity ,
            int completedQuantity ,
            int remainingQuantity ,
            PutawayStatus status ,
            String assigneeName ,
            String holdReason ,
            String heldStaffName ,
            LocalDateTime heldAt ,
            LocalDateTime createdAt ,
            LocalDateTime startedAt ,
            LocalDateTime completedAt ,
            List<PutawayLineDetailRes> lines) {
        public static PutawayDetailRes of(PutawayTask task , List<PutawayLineDetailRes> lines) {
            InboundOrder order = task.getInboundOrder();
            InventoryLot lot = task.getLot();
            Product product = lot.getProduct();

            return new PutawayDetailRes(
                    task.getId() , order.getId() , product.getId() ,
                    product.getName() , lot.getId() , lot.getLotNumber() , lot.getManufacturedDate() ,
                    lot.getExpirationDate() , product.getStorageType() , task.getPlannedQuantity() ,
                    task.getPlannedQuantity() - task.getRemainingQuantity() , task.getRemainingQuantity() ,
                    task.getStatus() ,
                    task.getAssignee() == null ? null : task.getAssignee().getName() ,
                    task.getHoldReason() ,
                    task.getHeldStaff() == null ? null : task.getHeldStaff().getName() ,
                    task.getHeldAt() , task.getCreatedAt() , task.getStartedAt() , task.getCompletedAt() , lines
            );
        }
    }

    // 위치별 적치 처리 이력 조회
    public record PutawayLineDetailRes(
            Long lineId ,
            Long storageLocationId ,
            String warehouseName ,
            String locationCode ,
            int quantity ,
            int remainingQuantity ,
            String processorName ,
            LocalDateTime createdAt) {}
}