package com.foodlogistics.inbound.putaway;

import jakarta.validation.constraints.*;

public class PutawayReq {
    /// 적치 작업
    public record CompletePutawayReq(
            @Positive
            @NotNull(message = "적치할 위치 지정은 필수입력입니다") Long storageLocationId ,
            @NotNull(message = "적치할 수량은 필수입력입니다")
            @Positive(message = "적치할 수량은 1이상이어야 합니다") Integer quantity ,
            @NotNull(message = "적치 잔여수량은 필수입력입니다")
            @PositiveOrZero(message = "적치 잔여수량은 0이상이어야 합니다") Integer remainingQuantity) {}

    /// 적치 보류
    public record HoldPutawayReq(
            @NotBlank(message = "보류 사유는 필수입력입니다") @Size(max = 1000) String holdReason) {}
}
