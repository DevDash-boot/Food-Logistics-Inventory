package com.foodlogistics.inventory.domain.stocktake.dto;

import java.time.LocalDateTime;
import com.foodlogistics.inventory.domain.stocktake.Stocktake;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.util.List;

public class StocktakeRequest {
    public record AddStocktake(

            @NotNull(message = "실사 대상 창고를 선택해 주세요.")
            @Positive(message = "창고 ID는 0보다 커야 합니다.")
            Long warehouseId,

            @NotEmpty(message = "실사 대상 재고를 선택해 주세요.")
            List<
//                    List내부 값까지 검증
                    @NotNull(message = "재고 ID는 필수입니다.")
                    @Positive(message = "재고 ID는 0보다 커야 합니다.")
                            Long> inventoryBalanceIds

    ) {
        public Stocktake toEntity(Warehouse warehouse, LocalDateTime startedAt) {
            return Stocktake.builder()
                    .warehouse(warehouse)
                    .startedAt(startedAt)
                    .build();
        }
    }

    // 개별 실사 대상의 실제 측정 수량
    public record CountLine(

            @NotNull(message = "실사 상세 ID는 필수입니다.")
            @Positive(message = "실사 상세 ID는 0보다 커야 합니다.")
            Long stocktakeLineId,

            @NotNull(message = "실측 수량을 입력해 주세요.")
            @PositiveOrZero(message = "실측 수량은 0 이상이어야 합니다.")
            Integer countedQuantity

    ) {
    }

    // 실사 대상 전체의 측정 결과 입력
    public record CompleteStocktake(

            @NotEmpty(message = "실사 결과를 입력해 주세요.")
            List<
                    @NotNull(message = "실사 상세 정보는 필수입니다.")
                    @Valid CountLine // CountLine 내부에 선언한 검증 어노테이션 실행을 위한 @Valid
                    > lines

    ) {
    }
}
