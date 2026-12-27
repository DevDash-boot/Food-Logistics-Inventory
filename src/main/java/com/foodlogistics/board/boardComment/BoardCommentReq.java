package com.foodlogistics.board.boardComment;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class BoardCommentReq {
    private BoardCommentReq() {
    }

    // 댓글 작성
    @Schema(name = "CommentCreateDto")
    public record CreateCommentDto(
            @NotBlank(message = "내용은 필수입니다.")
            @Size(max = 1000, message = "내용은 1000자 이하입니다.") String content) {
    }

    // 댓글 수정
    @Schema(name = "CommentUpdateDto")
    public record UpdateCommentDto(
            @NotBlank(message = "내용은 필수입니다.")
            @Size(max = 1000, message = "내용은 1000자 이하입니다.") String content) {
    }
}
