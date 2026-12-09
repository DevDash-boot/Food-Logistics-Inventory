package com.foodlogistics.outbound.outboundOrder;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class OutboundOrderRes {

    // 출고 요청 응답
    @Getter
    public static class OrderDto{
        private Long id;
        private OutboundStatus status;
        private LocalDateTime requestedDate;
        private Long customerId;
        private String customerName;
        private List<LineDto> lines = new ArrayList<>();

        public OrderDto(OutboundOrder order){
            this.id = order.getId();
            this.status = order.getStatus();
            this.requestedDate = order.getRequestedDate();
            this.customerId = order.getCustomer().getId();
            this.customerName = order.getCustomer().getName();
            for (OutboundLine line : order.getLines()) {
                this.lines.add(new LineDto(line));
            }
        }
    }

    // 출고 요청 재고 확인 응답 (조회 전용)
    @Getter
    public static class StockCheckDto {
        private Long id;
        private boolean allAvailable;
        private List<StockCheckLineDto> lines = new ArrayList<>();

        public StockCheckDto(OutboundOrder order, Map<Long, Integer> available) {
            this.id = order.getId();
            boolean all = true;
            for (OutboundLine line : order.getLines()) {
                int requested = line.getRequestedQuantity();
                int availableQty = available.getOrDefault(line.getProductId(), 0);
                int shortage = Math.max(0, requested - availableQty);
                if (shortage > 0) {
                    all = false;
                }
                this.lines.add(new StockCheckLineDto(line.getId(), line.getProductId(), requested, availableQty, shortage));
            }
            this.allAvailable = all;
        }
    }

    // 재고 확인 상품별 결과
    @Getter
    public static class StockCheckLineDto {
        private final Long lineId;
        private final Long productId;
        private final Integer requestedQuantity;
        private final Integer availableQuantity;
        private final Integer shortage;

        public StockCheckLineDto(Long lineId, Long productId, Integer requestedQuantity,
                                 Integer availableQuantity, Integer shortage) {
            this.lineId = lineId;
            this.productId = productId;
            this.requestedQuantity = requestedQuantity;
            this.availableQuantity = availableQuantity;
            this.shortage = shortage;
        }
    }

    // 출고 요청 상품 목록
    @Getter
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(name = "OutboundOrderLineResDto")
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
