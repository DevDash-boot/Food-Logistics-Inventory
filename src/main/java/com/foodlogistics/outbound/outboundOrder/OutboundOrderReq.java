package com.foodlogistics.outbound.outboundOrder;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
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

    // 출고 요청 상품
    @Schema(name = "OutboundOrderLineReqDto")
    public record LineDto(
            @NotNull(message = "상품은 필수입니다.") Long productId,
            @NotNull(message = "요청 수량은 필수입니다.")
            @Positive(message = "요청 수량은 0보다 커야합니다.") Integer requestedQuantity) {}

    // 검색 조건 
    @Schema(name = "OutboundOrderSearchDto")
    public record SearchDto(
            OutboundStatus status,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @Schema(description = "출고 우선순위(HIGH 상, NORMAL 중, LOW 하). 생략하면 전체")
            OutboundPriority priority,
            @Schema(description = "납기 조건(OVERDUE 오늘 이전, TODAY 오늘, SOON 내일부터 3일 안). 출고 완료·취소 요청은 제외. 생략하면 전체")
            OutboundDueFilter dueFilter,
            @Schema(description = "true면 출고 완료·취소를 뺀 진행 중 요청만")
            Boolean openOnly,
            @Schema(description = "이 날짜에 피킹을 완료한 요청만. 생략하면 전체")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate pickedOn) {}

    // 출고 요청 상품 수량 수정
    @Schema(name = "OutboundOrderChangeQuantityDto")
    public record ChangeQuantityDto(
            @NotNull(message = "요청 수량은 필수입니다.")
            @Positive(message = "요청 수량은 0보다 커야합니다.") Integer requestedQuantity) {}

    // 출고 요청 취소 사유, 본문을 보내면 사유는 필수다.
    @Schema(name = "OutboundOrderCancelDto")
    public record CancelDto(
            @NotNull(message = "취소 사유는 필수입니다.")
            @Schema(description = "CUSTOMER_REQUEST 출고처 요청, DUPLICATE_ORDER 중복 요청, WRONG_ENTRY 입력 오류, OUT_OF_STOCK 재고 부족, OTHER 기타(메모 필수)")
            OutboundCancelReason reason,
            @Size(max = 500, message = "취소 메모는 500자 이하입니다.") String memo) {}

    // 출고 요청 복사
    @Schema(name = "OutboundOrderCopyDto")
    public record CopyDto(
            @Schema(description = "새 요청의 출고 요청일. 생략하면 지금 요청할 수 있는 가장 이른 출고일")
            LocalDateTime requestedDate) {}

    // 출고 우선순위 변경
    @Schema(name = "OutboundOrderChangePriorityDto")
    public record ChangePriorityDto(
            @NotNull(message = "우선순위는 필수입니다.") OutboundPriority priority) {}

    // 출고 요청 변경, 보낸 값을 한 번에 저장한다
    @Schema(name = "OutboundOrderUpdateDto")
    public record UpdateDto(
            @Schema(description = "바꿀 출고 요청일. 생략하면 유지")
            LocalDateTime requestedDate,
            @Schema(description = "바꿀 출고처 id. 생략하면 유지")
            Long customerId,
            @Schema(description = "바꿀 우선순위(HIGH 상, NORMAL 중, LOW 하). 생략하면 유지")
            OutboundPriority priority,
            @Schema(description = "수량을 바꿀 상품. 생략한 상품은 유지")
            List<@Valid @NotNull UpdateLineDto> lines) {}

    // 출고 요청 변경에서 수량을 바꿀 상품
    @Schema(name = "OutboundOrderUpdateLineDto")
    public record UpdateLineDto(
            @NotNull(message = "출고 라인은 필수입니다.") Long lineId,
            @NotNull(message = "요청 수량은 필수입니다.")
            @Positive(message = "요청 수량은 0보다 커야합니다.") Integer requestedQuantity) {}
}
