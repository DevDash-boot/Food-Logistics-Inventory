package com.foodlogistics.inventory.domain.inventoryAdjustment.dto;

import com.foodlogistics.account.user.User;
import com.foodlogistics.inventory.domain.inventoryAdjustment.AdjustmentReasonType;
import com.foodlogistics.inventory.domain.inventoryAdjustment.InventoryAdjustment;
import com.foodlogistics.inventory.domain.stocktake.StocktakeLine;
import jakarta.validation.constraints.*;

import java.util.UUID;

public class InventoryAdjustmentRequest {

    public record AddAdjustment(

            @NotNull(message = "실사 ID는 필수입니다.")
            @Positive(message = "실사 ID는 0보다 커야 합니다.")
            Long stocktakeId,

            @NotNull(message = "실사 상세 ID는 필수입니다.")
            @Positive(message = "실사 상세 ID는 0보다 커야 합니다.")
            Long stocktakeLineId,

            @NotNull(message = "조정 수량을 입력해 주세요.")
            Integer quantityDelta,

            @NotNull(message = "조정 사유를 선택해 주세요.")
            AdjustmentReasonType reasonType,

            @NotBlank(message = "상세 조정 사유를 입력해 주세요.")
            @Size(max = 255, message = "조정 사유는 255자 이하여야 합니다.")
            String reason,

            @NotNull(message = "요청 ID는 필수입니다.")
            UUID requestId

    ) {
        public InventoryAdjustment toEntity(
                StocktakeLine stocktakeLine,
                User approver
        ) {
            return InventoryAdjustment.builder()
                    .stocktakeLine(stocktakeLine)
                    .quantityDelta(quantityDelta)
                    .reasonType(reasonType)
                    .reason(reason)
                    .approver(approver)
                    .requestId(requestId.toString())
                    .build();
        }
    }
}