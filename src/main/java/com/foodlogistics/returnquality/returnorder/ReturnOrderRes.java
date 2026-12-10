package com.foodlogistics.returnquality.returnorder;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDateTime;
import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ReturnOrderRes(Long id, Long outboundOrderId, ReturnOrderStatus status, String reason,
                             List<ReturnLineRes> lines, InspectionRes inspection) {

    public ReturnOrderRes(ReturnOrder returnOrder) {

        this(
                returnOrder.getId(),
                returnOrder.getOutboundOrder().getId(),
                returnOrder.getStatus(),
                returnOrder.getReason(),
                returnOrder.getLines().stream().map(ReturnLineRes::new).toList(),
                returnOrder.getInspections().stream().findFirst().map(InspectionRes::new).orElse(null));
    }

    public record ReturnLineRes(Long productId, Integer quantity) {
        public ReturnLineRes(ReturnLine line) {
            this(line.getProductId(), line.getQuantity());
        }
    }

    public record InspectionRes(InspectionResult result, Long inspectedBy, LocalDateTime inspectedAt, String note) {
        public InspectionRes(ReturnInspection inspection) {
            this(
                    inspection.getResult(),
                    inspection.getInspectedBy().getId(),
                    inspection.getInspectedAt(),
                    inspection.getNote());
        }
    }

}
