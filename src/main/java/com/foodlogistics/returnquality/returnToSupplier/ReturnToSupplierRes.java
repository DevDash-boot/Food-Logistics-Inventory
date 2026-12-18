package com.foodlogistics.returnquality.returnToSupplier;

import java.time.LocalDateTime;

public class ReturnToSupplierRes {

    /**
     * 반송 응답.
     */
    public record ReturnRes(
            Long returnToSupplierId , // 반송 요청시 생성된 기록
            Long processedByStaffId , // 어느 직원이 반송했는지
            Integer returnQuantity , // 얼마나 반송했는지
            Integer remainingQuantity  // 반송 후 남은 예상 수량
     ) {}
}
