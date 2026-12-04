package com.foodlogistics.outbound.outboundOrder;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public class OutboundOrderRes {

    // 출고 요청 응답
    @Getter
    public static class OrderDto{
        private Long id;
        private OutboundStatus status;
        private LocalDate requestedDate;
        private List<LineDto> lines = new ArrayList<>();

        public OrderDto(OutboundOrder order){
            this.id = order.getId();
            this.status = order.getStatus();
            this.requestedDate = order.getRequestedDate();
            for (OutboundLine line : order.getLines()) {
                this.lines.add(new LineDto(line));
            }
        }
    }

    // 출고 요청 상품 목록
    @Getter
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class LineDto {
        private Long id;
        private Long productId;
        private Integer requestedQuantity;
        @Setter
        private Integer availableQuantity;

        public LineDto(OutboundLine line) {
            this.id = line.getId();
            this.productId = line.getProductId();
            this.requestedQuantity = line.getRequestedQuantity();
        }
    }
}
