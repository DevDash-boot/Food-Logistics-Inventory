package com.foodlogistics.board.boardComment;

import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.board.boardPost.BoardPost;
import com.foodlogistics.board.boardPost.BoardPostRepository;
import com.foodlogistics.board.boardPost.BoardPostType;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.audit.AuditLogEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BoardCommentService {
    private final BoardCommentRepository boardCommentRepository;
    private final BoardPostRepository boardPostRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final UserRepository userRepository;
    private final Clock clock;

    private User getWriter(Long writerId) {
        return userRepository.findById(writerId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND_USER));
    }

    private BoardPost getHandover(Long organizationId, Long postId) {
        return boardPostRepository.findByIdAndOrganizationIdAndPostType(postId, organizationId, BoardPostType.HANDOVER)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "인수인계 글을 찾을 수 없습니다."));
    }

    // 댓글 작성
    @Transactional
    public BoardCommentRes.ListDto createComment(Long organizationId, Long postId, Long writerId, BoardCommentReq.CreateCommentDto req) {
        BoardPost post = getHandover(organizationId, postId);
        BoardComment comment = BoardComment.create(post, getWriter(writerId), req.content());
        boardCommentRepository.save(comment);
        return new BoardCommentRes.ListDto(comment);
    }

    // 댓글 수정
    @Transactional
    public BoardCommentRes.ListDto updateComment(JwtPrincipal principal, Long postId, Long commentId,
                                                 BoardCommentReq.UpdateCommentDto req) {
        getHandover(principal.organizationId(), postId);
        BoardComment comment = boardCommentRepository.findByIdAndPostId(commentId, postId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "댓글을 찾을 수 없습니다."));
        // 수정은 작성자 본인만 가능
        if (!comment.isWrittenBy(principal.userId())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "작성자만 수정할 수 있습니다.");
        }
        comment.edit(req.content(), LocalDateTime.now(clock));
        return new BoardCommentRes.ListDto(comment);
    }

    // 댓글 삭제
    @Transactional
    public void deleteComment(JwtPrincipal principal, Long postId, Long commentId) {
        getHandover(principal.organizationId(), postId);
        BoardComment comment = boardCommentRepository.findByIdAndPostId(commentId, postId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "댓글을 찾을 수 없습니다."));
        checkWriterOrAdmin(comment, principal);
        boardCommentRepository.delete(comment);
        eventPublisher.publishEvent(new AuditLogEvent(
                principal.organizationId(), principal.userId(), "BOARD_COMMENT_DELETED", "BoardComment",
                comment.getId(), "글 " + postId + "의 댓글 삭제, 작성자 " + comment.getWriter().getId()));
    }

    // 작성자 또는 ORG_ADMIN 만 통과
    private void checkWriterOrAdmin(BoardComment comment, JwtPrincipal principal) {
        boolean isAdmin = principal.authorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ORG_ADMIN"));

        if (!comment.isWrittenBy(principal.userId()) && !isAdmin) {
            throw new ApiException(ErrorCode.FORBIDDEN, "작성자 또는 관리자만 할 수 있습니다.");
        }
    }
}
