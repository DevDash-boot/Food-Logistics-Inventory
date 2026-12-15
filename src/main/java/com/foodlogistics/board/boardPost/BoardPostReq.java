package com.foodlogistics.board.boardPost;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class BoardPostReq {

    private BoardPostReq() {
    }

    // 공지 작성
    @Schema(name = "NoticeCreateDto")
    public record CreateNoticeDto(
            @NotBlank(message = "제목은 필수입니다.")
            @Size(max = 200, message = "제목은 200자 이하입니다.") String title,
            @NotBlank(message = "내용은 필수입니다.")
            @Size(max = 10000, message = "내용은 10000자 이하입니다.") String content,
            Boolean pinned) {

        public CreateNoticeDto {
            pinned = pinned != null && pinned;
        }
    }

    // 공지 수정
    @Schema(name = "NoticeUpdateDto")
    public record UpdateNoticeDto(
            @NotBlank(message = "제목은 필수입니다.")
            @Size(max = 200, message = "제목은 200자 이하입니다.") String title,
            @NotBlank(message = "내용은 필수입니다.")
            @Size(max = 10000, message = "내용은 10000자 이하입니다.") String content,
            @NotNull(message = "상단 고정 여부는 필수입니다.") Boolean pinned) {
    }

    // 인수인계 작성
    @Schema(name = "HandoverCreateDto")
    public record CreateHandoverDto(
            @NotNull(message = "분류는 필수입니다.") BoardPostCategory category,
            @NotBlank(message = "제목은 필수입니다.")
            @Size(max = 200, message = "제목은 200자 이하입니다.") String title,
            @NotBlank(message = "내용은 필수입니다.")
            @Size(max = 10000, message = "내용은 10000자 이하입니다.") String content) {
    }

    // 인수인계 수정
    @Schema(name = "HandoverUpdateDto")
    public record UpdateHandoverDto(
            @NotNull(message = "분류는 필수입니다.") BoardPostCategory category,
            @NotBlank(message = "제목은 필수입니다.")
            @Size(max = 200, message = "제목은 200자 이하입니다.") String title,
            @NotBlank(message = "내용은 필수입니다.")
            @Size(max = 10000, message = "내용은 10000자 이하입니다.") String content) {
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
                                    Long writerId, String keyword) {
    }
}
