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

import java.time.LocalDate;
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

    // 분류가 출고인 인수인계에만 붙이는 출고 요청 번호, 외래키 없이 번호만 저장
    @Column(name = "outbound_order_id")
    private Long outboundOrderId;

    // 공지 노출 기간, 둘 다 null이면 기간 제한 없이 고정
    @Column(name = "display_start_date")
    private LocalDate displayStartDate;

    @Column(name = "display_end_date")
    private LocalDate displayEndDate;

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

    // 노출 종료일이 시작일보다 앞서면 안 된다. 둘 중 하나가 비어 있으면 그쪽은 제한이 없다.
    private static void validateDisplayPeriod(LocalDate displayStartDate, LocalDate displayEndDate) {
        if (displayStartDate != null && displayEndDate != null && displayEndDate.isBefore(displayStartDate)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "노출 종료일은 시작일보다 빠를 수 없습니다.");
        }
    }

    // 공지사항 생성
    public static BoardPost createNotice(Organization organization, User writer, String title,
                                         String content, boolean pinned, LocalDate displayStartDate, LocalDate displayEndDate) {
        if (organization == null || writer == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "조직과 작성자는 필수입니다.");
        }
        validateBoard(title, content);
        validateDisplayPeriod(displayStartDate, displayEndDate);
        BoardPost post = new BoardPost();
        post.organization = organization;
        post.writer = writer;
        post.title = title;
        post.content = content;
        post.postType = BoardPostType.NOTICE;
        post.pinned = pinned;
        post.displayStartDate = displayStartDate;
        post.displayEndDate = displayEndDate;
        return post;
    }

    // 공지 대상 파트, null은 전체. 표시용이며 조회 권한과 무관
    public void changeTargetPart(BoardPostCategory category) {
        if (postType != BoardPostType.NOTICE) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "공지사항만 대상을 정할 수 있습니다.");
        }
        this.category = category;
    }

    // 출고 요청 번호는 분류가 출고일 때만 붙일 수 있다.
    private static void validateOutboundOrderId(BoardPostCategory category, Long outboundOrderId) {
        if (outboundOrderId == null) {
            return;
        }
        if (outboundOrderId <= 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "출고 요청 번호는 1 이상이어야 합니다.");
        }
        if (category != BoardPostCategory.OUTBOUND) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "출고 요청 번호는 분류가 출고일 때만 붙일 수 있습니다.");
        }
    }

    // 인수인계 생성
    public static BoardPost createHandover(Organization organization, User writer,
                                           BoardPostCategory category, String title, String content,
                                           Long outboundOrderId) {
        if (organization == null || writer == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "조직과 작성자는 필수입니다.");
        }
        if (category == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "분류는 필수입니다.");
        }
        validateBoard(title, content);
        validateOutboundOrderId(category, outboundOrderId);
        BoardPost post = new BoardPost();
        post.organization = organization;
        post.writer = writer;
        post.category = category;
        post.outboundOrderId = outboundOrderId;
        post.title = title;
        post.content = content;
        post.postType = BoardPostType.HANDOVER;
        post.status = BoardPostStatus.OPEN;
        post.pinned = false;
        return post;
    }

    // 공지사항 수정, 노출 기간이 null이면 그 기간 제한을 지운다.
    public void updateNotice(String title, String content, boolean pinned,
                             LocalDate displayStartDate, LocalDate displayEndDate) {
        if (postType != BoardPostType.NOTICE) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "공지사항만 수정할 수 있습니다.");
        }
        validateBoard(title, content);
        validateDisplayPeriod(displayStartDate, displayEndDate);
        this.title = title;
        this.content = content;
        this.pinned = pinned;
        this.displayStartDate = displayStartDate;
        this.displayEndDate = displayEndDate;
    }

    // 인수인계 수정, 출고 요청 번호가 null이면 연결을 지운다.
    public void updateHandover(BoardPostCategory category, String title, String content, Long outboundOrderId) {
        if (postType != BoardPostType.HANDOVER) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "인수인계 글만 수정할 수 있습니다.");
        }
        if (category == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "분류는 필수입니다.");
        }
        validateBoard(title, content);
        validateOutboundOrderId(category, outboundOrderId);
        this.category = category;
        this.outboundOrderId = outboundOrderId;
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
