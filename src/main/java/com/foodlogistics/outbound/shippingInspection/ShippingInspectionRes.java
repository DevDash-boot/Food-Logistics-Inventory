package com.foodlogistics.outbound.shippingInspection;

import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import lombok.Getter;

public class ShippingInspectionRes {

    @Getter
    public static class InspectionDto {
        private final Long id;
        private final Long outboundOrderId;
        private final ShippingInspectionResult result;
        private final String reason;
        private final OutboundStatus outboundStatus;

        public InspectionDto(ShippingInspection shippingInspection) {
            this.id = shippingInspection.getId();
            this.outboundOrderId = shippingInspection.getOutboundOrder().getId();
            this.result = shippingInspection.getResult();
            this.reason = shippingInspection.getReason();
            this.outboundStatus = shippingInspection.getOutboundOrder().getStatus();
        }
    }
}
