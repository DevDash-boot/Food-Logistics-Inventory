package com.foodlogistics.inbound.inbound_order;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.LocalDate;
import java.util.List;

public class InboundOrderReq {
    public record OrderReq(
            @NotNull(message = "거래처는 필수입력입니다") Long supplierId ,
            @NotNull(message = "입고예정일은 필수입력입니다") LocalDate expectedDate ,
            @NotNull(message = "입고 상품목록은 필수입력입니다") List<InboundLine> inboundLines) {}

}
