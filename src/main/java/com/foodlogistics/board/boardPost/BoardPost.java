package com.foodlogistics.board.boardPost;

import com.foodlogistics.account.user.User;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDateTime;

@Entity
@Getter
@Table(name = "board_post_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BoardPost {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "writer_id", nullable = false)
    private User writer;    // 작성자

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BoardPostType postType;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private BoardPostCategory category;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private BoardPostStatus status;

    @Column(nullable = false)
    private boolean pinned; // 고정 - 공지만 true 가능

    @Column(nullable = false, length = 200)
    private String title;   // 게시글 제목

    @Column(nullable = false, columnDefinition = "text")
    private String content; // 내용

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(nullable = false)
    private LocalDateTime updatedAt;

    private static void validateBoard(String title, String content) {
        if (title == null || title.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "제목은 필수입니다.");
        }
        if (title.length() > 200) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "제목은 200자 이하여야 합니다.");
        }
        if (content == null || content.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "내용은 필수입니다.");
        }
    }

    // 공지사항 생성
    public static BoardPost createNotice(Organization organization, User writer, String title,
                                         String content, boolean pinned) {
        if (organization == null || writer == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "조직과 작성자는 필수입니다.");
        }
        validateBoard(title, content);
        BoardPost post = new BoardPost();
        post.organization = organization;
        post.writer = writer;
        post.title = title;
        post.content = content;
        post.postType = BoardPostType.NOTICE;
        post.pinned = pinned;
        return post;
    }

    // 인수인계 생성
    public static BoardPost createHandover(Organization organization, User writer,
                                           BoardPostCategory category, String title, String content) {
        if (organization == null || writer == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "조직과 작성자는 필수입니다.");
        }
        if (category == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "분류는 필수입니다.");
        }
        validateBoard(title, content);
        BoardPost post = new BoardPost();
        post.organization = organization;
        post.writer = writer;
        post.category = category;
        post.title = title;
        post.content = content;
        post.postType = BoardPostType.HANDOVER;
        post.status = BoardPostStatus.OPEN;
        post.pinned = false;
        return post;
    }

    // 공지사항 수정
    public void updateNotice(String title, String content, boolean pinned) {
        if (postType != BoardPostType.NOTICE) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "공지사항만 수정할 수 있습니다.");
        }
        validateBoard(title, content);
        this.title = title;
        this.content = content;
        this.pinned = pinned;
    }

    // 인수인계 수정
    public void updateHandover(BoardPostCategory category, String title, String content) {
        if (postType != BoardPostType.HANDOVER) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "인수인계 글만 수정할 수 있습니다.");
        }
        if (category == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "분류는 필수입니다.");
        }
        validateBoard(title, content);
        this.category = category;
        this.title = title;
        this.content = content;
    }

    // 처리 상태 변경
    public void changeStatus(BoardPostStatus status) {
        if (postType != BoardPostType.HANDOVER) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "인수인계 글만 처리 상태를 바꿀 수 있습니다.");
        }
        if (status == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "처리 상태는 필수입니다.");
        }
        this.status = status;
    }

    // 작성자 확인
    public boolean isWrittenBy(Long userId) {
        return writer.getId().equals(userId);
    }
}
