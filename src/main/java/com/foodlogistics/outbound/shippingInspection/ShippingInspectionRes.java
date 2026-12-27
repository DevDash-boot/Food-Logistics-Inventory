package com.foodlogistics.outbound.shippingInspection;

import com.foodlogistics.outbound.outboundOrder.OutboundStatus;

public class ShippingInspectionRes {

    // 출고 검수 응답
    public record InspectionDto(Long id, Long outboundOrderId, ShippingInspectionResult result,
                                String reason, OutboundStatus outboundStatus) {
        public InspectionDto(ShippingInspection shippingInspection) {
            this(shippingInspection.getId(), shippingInspection.getOutboundOrder().getId(),
                    shippingInspection.getResult(), shippingInspection.getReason(),
                    shippingInspection.getOutboundOrder().getStatus());
        }
    }

    // 검수 불합격 사유별 통계 응답
    public record FailReasonDto(String reason, long count) {
        public FailReasonDto(ShippingInspectionRepository.FailReasonRow row) {
            this(row.reason(), row.count());
        }
    }
}
