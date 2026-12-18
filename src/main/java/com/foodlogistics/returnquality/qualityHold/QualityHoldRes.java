package com.foodlogistics.returnquality.qualityHold;

import java.time.LocalDateTime;

public class QualityHoldRes {

    /// 격리 재고조회.
    public record HoldListRes(
            Long qualityHoldId ,
            Long orderId ,
            String lotNumber ,
            String reason ,
            String productName ,
            String supplierName ,
            String handledByStaffName ,
            int quantity , // 최초 격리수량
            int remainingQuantity , // 현재 남은 격리 수량
            LocalDateTime createdAt // 최초 격리시간
    ) {}
}
