package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/*
 from : 원하는 필드들만 골라서 원하는 DTO들만 응답할 때.
 of : 여러 객체들을 조합해서 함께 보낼때 사용.
 */
public class InboundOrderRes {
    /**
     ****** 입고 등록시 ******
     */
    public record InboundRes(
            Long inboundOrderId ,
            Long supplierId ,
            String supplierName ,
            LocalDate expectedDate ,
            InboundStatus status ,
            List<InboundLineRes> lines) {
        public static InboundRes of(InboundOrder order , List<InboundLine> line){
            return new InboundRes(order.getId() , order.getSupplier().getId() ,
                    order.getSupplier().getName() , order.getExpectedDate() , order.getStatus() ,
                    line.stream().map(InboundLineRes::from).toList());
        }
    }

    // 입고 등록시 상품 상세항목
    public record InboundLineRes(
            Long inboundLineId ,
            Long productId ,
            String productName ,
            int expectedQuantity ,
            Integer receivedQuantity){
        public static InboundLineRes from(InboundLine line) {
            return new InboundLineRes(line.getId() , line.getProduct().getId() ,
                    line.getProduct().getName() , line.getExpectedQuantity() , line.getReceivedQuantity());
        }
    }

    /**
     ****** 검수 시 ******
     */
    public record ReceivingInspectionRes(
            Long inboundOrderId ,
            InboundStatus status ,
            List<InspectionDetailRes> inspections){
        public static ReceivingInspectionRes of(InboundOrder order , List<ReceivingInspection> detailRes) {
            return new ReceivingInspectionRes(order.getId() , order.getStatus() ,
                    detailRes.stream().map(InspectionDetailRes::from).toList());
        }
    }

    // 검수 상세항목
    public record InspectionDetailRes(
            Long inspectionId ,
            Long inboundLineId ,
            Long inspectorId ,
            String inspectorName ,
            String productName ,
            int receivedQuantity ,
            int passQuantity,
            int failQuantity,
            InboundInspectionResult result ,
            BigDecimal temperature ,
            LocalDateTime manufactureDate,
            LocalDateTime expirationDate ,
            String reason ,
            LocalDateTime inspectedAt) {
        public static InspectionDetailRes from(ReceivingInspection inspection) {
            return new InspectionDetailRes(inspection.getId() , inspection.getInboundLine().getId() ,
                    inspection.getInspector().getId() , inspection.getInspector().getName() ,
                    inspection.getInboundLine().getProduct().getName() , inspection.getReceivedQuantity(),
                    inspection.getPassQuantity()  ,inspection.getFailQuantity() ,
                    inspection.getResult() , inspection.getTemperature() , inspection.getManufactureDate() ,
                    inspection.getExpirationDate() , inspection.getReason() , inspection.getInspectedAt());
        }
    }

    /**
     ****** 입고 확정 ******
     */
    public record ConfirmRes(
            Long inboundOrderId ,
            InboundStatus status ,
            List<ConfirmLotDetailRes> lots) {
        public static ConfirmRes of(InboundOrder order , List<ReceivingInspection> inspections) {
            return new ConfirmRes(order.getId() , order.getStatus() ,
                    inspections.stream().map(ConfirmLotDetailRes::from).toList());
        }
    }

    // 입고 확정 LOT 상세
    public record ConfirmLotDetailRes(
            Long lotId ,
            String lotNumber ,
            Long productId ,
            String productName ,
            int confirmQuantity ,
            LocalDate manufactureDate ,
            LocalDate expirationDate) {
        public static ConfirmLotDetailRes from(ReceivingInspection r) {
            InventoryLot lot = r.getInventoryLot();
            return new ConfirmLotDetailRes(lot.getId() , lot.getLotNumber() , lot.getProduct().getId() ,
                    lot.getProduct().getName() , r.getPassQuantity() , lot.getManufacturedDate()
             , lot.getExpirationDate());
        }
    }

    /**
     ****** 입고 등록서 조회 ******
     */
    public record InboundListRes(
            Long inboundOrderId ,
            String supplierName ,
            InboundStatus status ,
            LocalDate expectedDate ,
            LocalDateTime createdAt ,
            Long lineCount) {}

    /**
     ****** 입고 상세항목 조회 ******
     */
    public record InboundDetailRes(
            Long inboundOrderId ,
            Long supplierId ,
            String supplierName ,
            LocalDate expectedDate ,
            LocalDateTime createdAt ,
            InboundStatus status ,
            List<InboundLineDetailRes> lineDetailRes) {
        public static InboundDetailRes of(InboundOrder order , List<InboundLineDetailRes> res){
            return new InboundDetailRes(order.getId() , order.getSupplier().getId() ,
                    order.getSupplier().getName() , order.getExpectedDate() , order.getCreatedAt() ,
                    order.getStatus() , res);
        }
    }

    // 입고 상세조회시 필요한 항목
    public record InboundLineDetailRes(
            Long inboundLineId ,
            Long productId ,
            String productName ,
            int expectedQuantity ,
            Integer receivedQuantity ,
            String missingReason,
            Integer lotReceivedQuantity ,
            Long inspectionId ,
            Long inspectorId ,
            String inspectorName ,
            Integer passQuantity ,
            Integer failQuantity ,
            InboundInspectionResult result ,
            BigDecimal temperature ,
            LocalDateTime manufactureDate ,
            LocalDateTime expirationDate ,
            String reason ,
            Long lotId ,
            String lotNumber) {}
}
