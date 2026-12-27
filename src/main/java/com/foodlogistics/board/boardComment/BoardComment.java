package com.foodlogistics.board.boardComment;

import com.foodlogistics.account.user.User;
import com.foodlogistics.board.boardPost.BoardPost;
import com.foodlogistics.board.boardPost.BoardPostType;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

// 인수인계 글에 다는 댓글
@Entity
@Getter
@Table(name = "board_comment_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BoardComment {

    private static final int MAX_CONTENT_LENGTH = 1000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false)
    private BoardPost post; // 게시글

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "writer_id", nullable = false)
    private User writer;    // 작성자

    @Column(nullable = false, length = MAX_CONTENT_LENGTH)
    private String content; // 내용

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column
    private LocalDateTime updatedAt; // 수정하지 않은 댓글은 null

    // 댓글 작성
    public static BoardComment create(BoardPost post, User writer, String content) {
        if (post == null || post.getPostType() != BoardPostType.HANDOVER) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "인수인계 글에만 댓글을 달 수 있습니다.");
        }
        if (writer == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "작성자는 필수입니다.");
        }
        validateContent(content);
        BoardComment comment = new BoardComment();
        comment.post = post;
        comment.writer = writer;
        comment.content = content;
        return comment;
    }

    // 댓글 내용 수정
    public void edit(String content, LocalDateTime editedAt) {
        validateContent(content);
        this.content = content;
        this.updatedAt = editedAt;
    }

    private static void validateContent(String content) {
        if (content == null || content.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "댓글 내용은 필수입니다.");
        }
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "댓글은 1000자 이하여야 합니다.");
        }
    }

    // 삭제 권한 확인용
    public boolean isWrittenBy(Long userId) {
        return writer.getId().equals(userId);
    }
}
