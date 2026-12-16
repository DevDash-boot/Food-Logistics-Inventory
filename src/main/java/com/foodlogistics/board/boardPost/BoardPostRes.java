package com.foodlogistics.board.boardPost;

import com.foodlogistics.board.boardComment.BoardCommentRes;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.List;

public class BoardPostRes {

    // 목록 한 건 (본문 제외). 공지는 category, status 가 null 이다.
    @Schema(name = "BoardPostListDto")
    @Getter
    public static class ListDto {
        private Long id;
        private BoardPostCategory category;
        private BoardPostStatus status;
        private boolean pinned;
        private String title;
        private Long writerId;
        private LocalDateTime createdAt;

        public ListDto(BoardPost boardPost) {
            this.id = boardPost.getId();
            this.category = boardPost.getCategory();
            this.status = boardPost.getStatus();
            this.pinned = boardPost.isPinned();
            this.title = boardPost.getTitle();
            this.writerId = boardPost.getWriter().getId();
            this.createdAt = boardPost.getCreatedAt();
        }
    }
    
    // 상세
    @Schema(name = "BoardPostDetailDto")
    @Getter
    public static class DetailDto extends ListDto {
        private final List<BoardCommentRes.ListDto> comments;
        private String content;
        private LocalDateTime updatedAt;

        public DetailDto(BoardPost boardPost) {
            this(boardPost, List.of());
        }

        public DetailDto(BoardPost boardPost, List<BoardCommentRes.ListDto> comments) {
            super(boardPost);
            this.content = boardPost.getContent();
            this.updatedAt = boardPost.getUpdatedAt();
            this.comments = comments;
        }
    }
}
