package com.foodlogistics.board.boardPost;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

public class BoardPostReq {

    private BoardPostReq() {
    }

    // 공지 작성, 노출 기간을 보내지 않으면 기간 제한이 없다.
    @Schema(name = "NoticeCreateDto")
    public record CreateNoticeDto(
            @NotBlank(message = "제목은 필수입니다.")
            @Size(max = 200, message = "제목은 200자 이하입니다.") String title,
            @NotBlank(message = "내용은 필수입니다.")
            @Size(max = 10000, message = "내용은 10000자 이하입니다.") String content,
            Boolean pinned, LocalDate displayStartDate, LocalDate displayEndDate,
            @Schema(description = "대상 파트. 생략하면 전체") BoardPostCategory category) {

        public CreateNoticeDto {
            pinned = pinned != null && pinned;
        }
    }

    // 공지 수정, 노출 기간을 보내지 않으면 기간 제한이 지워진다.
    @Schema(name = "NoticeUpdateDto")
    public record UpdateNoticeDto(
            @NotBlank(message = "제목은 필수입니다.")
            @Size(max = 200, message = "제목은 200자 이하입니다.") String title,
            @NotBlank(message = "내용은 필수입니다.")
            @Size(max = 10000, message = "내용은 10000자 이하입니다.") String content,
            @NotNull(message = "상단 고정 여부는 필수입니다.") Boolean pinned,
            LocalDate displayStartDate, LocalDate displayEndDate,
            @Schema(description = "대상 파트. 생략하면 전체") BoardPostCategory category) {
    }

    // 인수인계 작성
    @Schema(name = "HandoverCreateDto")
    public record CreateHandoverDto(
            @NotNull(message = "분류는 필수입니다.") BoardPostCategory category,
            @NotBlank(message = "제목은 필수입니다.")
            @Size(max = 200, message = "제목은 200자 이하입니다.") String title,
            @NotBlank(message = "내용은 필수입니다.")
            @Size(max = 10000, message = "내용은 10000자 이하입니다.") String content,
            @Positive(message = "출고 요청 번호는 1 이상입니다.") Long outboundOrderId) {
    }

    // 인수인계 수정, 출고 요청 번호를 보내지 않으면 연결이 지워진다.
    @Schema(name = "HandoverUpdateDto")
    public record UpdateHandoverDto(
            @NotNull(message = "분류는 필수입니다.") BoardPostCategory category,
            @NotBlank(message = "제목은 필수입니다.")
            @Size(max = 200, message = "제목은 200자 이하입니다.") String title,
            @NotBlank(message = "내용은 필수입니다.")
            @Size(max = 10000, message = "내용은 10000자 이하입니다.") String content,
            @Positive(message = "출고 요청 번호는 1 이상입니다.") Long outboundOrderId) {
    }

    // 인수인계 처리 상태 변경
    @Schema(name = "HandoverStatusDto")
    public record StatusDto(
            @NotNull(message = "처리 상태는 필수입니다.") BoardPostStatus status) {
    }

    // 공지 검색 조건
    @Schema(name = "NoticeSearchDto")
    public record NoticeSearchDto(String keyword) {
    }

    // 인수인계 검색 조건
    @Schema(name = "HandoverSearchDto")
    public record HandoverSearchDto(BoardPostCategory category, BoardPostStatus status,
                                    Long writerId, String keyword, Boolean mine, Integer staleDays) {
    }
}
