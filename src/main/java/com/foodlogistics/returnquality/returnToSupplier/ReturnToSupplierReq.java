package com.foodlogistics.returnquality.returnToSupplier;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public class ReturnToSupplierReq {

    /**
     * 반송
     */
    public record ReturnReq(
            @NotNull(message = "반송 요청할 격리상품의 기록은 필수입력입니다") Long qualityHoldId ,
            @NotNull(message = "반송 요청할 상품의 수량은 필수입력입니다")
            @Positive(message = "수량은 1이상이어야 합니다") Integer returnQuantity ,
            @NotBlank(message = "반송 요청사유는 필수입력입니다") @Size(max = 1000) String reason ,
            @NotNull(message = "격리 잔량은 필수입력입니다")
            @Positive(message = "격리 잔량은 1이상이어야 합니다") Integer remainingQuantity // 사용자가 실수로 중복요청했을때 방지.
    ) {}
}
