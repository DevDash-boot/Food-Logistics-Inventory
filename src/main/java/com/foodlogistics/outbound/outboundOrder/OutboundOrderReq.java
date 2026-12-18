package com.foodlogistics.outbound.outboundOrder;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

public class OutboundOrderReq {

    private OutboundOrderReq() {}

    // 출고 요청 생성
    @Schema(name = "OutboundOrderCreateDto")
    public record CreateDto(
            @NotNull(message = "출고일은 필수입니다.") LocalDateTime requestedDate,
            @NotNull(message = "출고처는 필수입니다.") Long customerId,
            @NotEmpty(message = "출고 상품은 1개 이상입니다.") List<@Valid @NotNull LineDto> lines,
            @Schema(description = "출고 우선순위(HIGH 상, NORMAL 중, LOW 하). 생략하면 NORMAL")
            OutboundPriority priority) {}

    // 츨고 요청 상품
    @Schema(name = "OutboundOrderLineReqDto")
    public record LineDto(
            @NotNull(message = "상품은 필수입니다.") Long productId,
            @NotNull(message = "요청 수량은 필수입니다.")
            @Positive(message = "요청 수량은 0보다 커야합니다.") Integer requestedQuantity) {}

    // 검색 조건 (priority: 선택, 보내지 않으면 전체. 잘못된 값은 공통 예외 처리가 400으로 돌려준다)
    @Schema(name = "OutboundOrderSearchDto")
    public record SearchDto(
            OutboundStatus status,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @Schema(description = "출고 우선순위(HIGH 상, NORMAL 중, LOW 하). 생략하면 전체")
            OutboundPriority priority) {}

    // 출고 요청 상품 수량 수정
    @Schema(name = "OutboundOrderChangeQuantityDto")
    public record ChangeQuantityDto(
            @NotNull(message = "요청 수량은 필수입니다.")
            @Positive(message = "요청 수량은 0보다 커야합니다.") Integer requestedQuantity) {}

    // 출고 우선순위 변경
    @Schema(name = "OutboundOrderChangePriorityDto")
    public record ChangePriorityDto(
            @NotNull(message = "우선순위는 필수입니다.") OutboundPriority priority) {}
}
