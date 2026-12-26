package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.account.user.User;
import jakarta.persistence.Column;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public class InboundOrderReq {
    public record OrderReq(
            @NotNull(message = "거래처는 필수입력입니다") Long supplierId ,
            @NotNull(message = "입고예정일은 필수입력입니다") @FutureOrPresent(message = "입고예정일은 오늘 이후여야 합니다") LocalDate expectedDate ,
            @NotEmpty(message = "입고 상품목록은 필수입력입니다") List<@NotNull @Valid LineReq> inboundLines) {}

    public record LineReq(
            @NotNull(message = "입고예정 수량은 필수입력입니다") @Positive(message = "수량은 1이상이어야 합니다") Integer expectedQuantity ,
            @NotNull(message = "입고상품은 필수입력입니다") Long productId) {}


    public record OrderInspectionReq( @NotEmpty List<@NotNull @Valid InspectionReq> inspectionLines) {}

    public record InspectionReq(
            @NotNull(message = "입고 상세항목은 필수입력입니다") Long inboundLineId ,
            @NotNull(message = "입고 실수량은 필수입력입니다") @Positive Integer receivedQuantity ,
            @NotNull(message = "제조일은 필수입력입니다") LocalDateTime manufactureDate ,
            @NotNull(message = "유통기한은 필수입력입니다") LocalDateTime expirationDate ,
            @Size(max = 1000) String reason ,
            @Digits(integer = 2 , fraction = 2 , message = "상품온도는 필수입력입니다") BigDecimal temperature ,
            @NotNull(message = "합격 수량은 필수입력입니다") @PositiveOrZero Integer passQuantity ,
            @NotNull(message = "불합격 수량은 필수입력입니다") @PositiveOrZero Integer failQuantity) {}

    // NotNull이 List 내부에 있어서 배열안에 null이 존재할때만 걸리고 빈 값은 걸리지 않음. --> 빈값(수정안할 필드)은 서비스에서 검증.
    public record UpdateOrderReq(
            Long supplierId ,
            @FutureOrPresent(message = "변경할 입고예정일은 오늘 이후여야 합니다") LocalDate expectedDate ,
            List<@NotNull @Valid LineReq> addLines ,
            List<@NotNull @Valid UpdateLineReq> updateLines ,
            List<@NotNull Long> deleteLineIds) {}

    public record UpdateLineReq(
            @NotNull(message = "입고 상세항목은 필수입력입니다") Long inboundLineId ,
            Long productId ,
            @Positive(message = "수량은 1이상이어야합니다") Integer expectedQuantity) {}
}
