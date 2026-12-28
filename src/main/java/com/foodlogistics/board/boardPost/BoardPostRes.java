package com.foodlogistics.board.boardPost;

import com.foodlogistics.board.boardComment.BoardCommentRes;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;

import java.time.LocalDate;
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
        private String writerName;
        private LocalDateTime createdAt;
        private boolean stale;  // 처리 전 상태로 기준 시각까지 지난 인수인계 글
        private Long outboundOrderId;  // 연결한 출고 요청 번호, 없으면 null
        private LocalDate displayStartDate;  // 공지 노출 시작일, 없으면 null
        private LocalDate displayEndDate;  // 공지 노출 종료일, 없으면 null

        public ListDto(BoardPost boardPost) {
            this(boardPost, null);
        }

        // staleLine 이전에 작성된 처리 전 글이면 stale
        public ListDto(BoardPost boardPost, LocalDateTime staleLine) {
            this.id = boardPost.getId();
            this.category = boardPost.getCategory();
            this.status = boardPost.getStatus();
            this.pinned = boardPost.isPinned();
            this.title = boardPost.getTitle();
            this.writerId = boardPost.getWriter().getId();
            this.writerName = boardPost.getWriter().getName();
            this.createdAt = boardPost.getCreatedAt();
            this.outboundOrderId = boardPost.getOutboundOrderId();
            this.displayStartDate = boardPost.getDisplayStartDate();
            this.displayEndDate = boardPost.getDisplayEndDate();
            this.stale = staleLine != null
                    && boardPost.getStatus() == BoardPostStatus.OPEN
                    && !boardPost.getCreatedAt().isAfter(staleLine);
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
            this(boardPost, comments, null);
        }

        public DetailDto(BoardPost boardPost, List<BoardCommentRes.ListDto> comments, LocalDateTime staleLine) {
            super(boardPost, staleLine);
            this.content = boardPost.getContent();
            this.updatedAt = boardPost.getUpdatedAt();
            this.comments = comments;
        }
    }
}
