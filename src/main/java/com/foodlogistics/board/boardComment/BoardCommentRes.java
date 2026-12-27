package com.foodlogistics.board.boardComment;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;

import java.time.LocalDateTime;

public class BoardCommentRes {

    @Schema(name = "BoardCommentListDto")
    @Getter
    public static class ListDto {
        private Long id;
        private Long writerId;
        private String writerName;
        private String content;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;  // 수정하지 않은 댓글은 null

        public ListDto(BoardComment boardComment) {
            this.id = boardComment.getId();
            this.writerId = boardComment.getWriter().getId();
            this.writerName = boardComment.getWriter().getName();
            this.content = boardComment.getContent();
            this.createdAt = boardComment.getCreatedAt();
            this.updatedAt = boardComment.getUpdatedAt();
        }
    }
}
