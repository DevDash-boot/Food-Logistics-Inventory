package com.foodlogistics.returnquality.returnToSupplier;

import java.time.LocalDateTime;

public class ReturnToSupplierRes {

    /// 반송 처리. --> remainingQuantity 응답해서 사용자가 중복 반송처리요청 못하게 막음.
    public record ReturnRes(
            Long returnToSupplierId , // 반송 요청시 생성된 기록
            Long processedByStaffId , // 어느 직원이 반송했는지
            Integer returnQuantity , // 얼마나 반송했는지
            Integer remainingQuantity  // 반송 후 남은 수량
     ) {}


    /// 반송 기록 조회.
    public record ReturnListRes(
            Long returnToSupplierId ,
            Long orderId ,
            Long qualityHoldId ,
            String lotNumber ,
            String productName ,
            String supplierName ,
            String reason ,
            String processorName ,
            int returnQuantity ,
             LocalDateTime processedAt) {}

}
