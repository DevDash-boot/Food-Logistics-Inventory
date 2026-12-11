package com.foodlogistics.inbound.inbound_order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.FutureOrPresent;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.LocalDate;
import java.util.List;

public class InboundOrderReq {
    public record OrderReq(
            @NotNull(message = "거래처는 필수입력입니다") Long supplierId ,
            @NotNull(message = "입고예정일은 필수입력입니다") @FutureOrPresent(message = "입고예정일은 금일 이후여야 합니다") LocalDate expectedDate ,
            @NotEmpty(message = "입고 상품목록은 필수입력입니다") List<@NotNull @Valid LineReq> inboundLines) {}

    public record LineReq(
            @NotNull(message = "입고예정 수량은 필수입력입니다") @Positive(message = "수량은 1이상이어야 합니다") Integer expectedQuantity ,
            @NotNull(message = "입고상품은 필수입력입니다") Long productId) {}
}
