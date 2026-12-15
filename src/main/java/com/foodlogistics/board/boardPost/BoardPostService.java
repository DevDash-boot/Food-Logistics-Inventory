package com.foodlogistics.board.boardPost;

import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.board.boardComment.BoardCommentRepository;
import com.foodlogistics.board.boardComment.BoardCommentRes;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.common.audit.AuditLogEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BoardPostService {
    private final BoardPostRepository boardPostRepository;
    private final OrganizationRepository organizationRepository;
    private final BoardCommentRepository boardCommentRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final UserRepository userRepository;

    private User getWriter(Long writerId) {
        return userRepository.findById(writerId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND_USER));
    }

    // 감사 로그. 상태 변경과 삭제처럼 글만 봐서는 누가 했는지 알 수 없는 동작을 남긴다.
    private void publishAudit(JwtPrincipal principal, String action, Long postId, String summary) {
        eventPublisher.publishEvent(new AuditLogEvent(
                principal.organizationId(), principal.userId(), action, "BoardPost", postId, summary));
    }

    // ===========================================
    // 공지사항
    // ===========================================

    private BoardPost getNotice(Long organizationId, Long id) {
        return boardPostRepository.findByIdAndOrganizationIdAndPostType(id, organizationId, BoardPostType.NOTICE)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "공지사항을 찾을 수 없습니다."));
    }

    // 공지사항 작성
    @Transactional
    public BoardPostRes.DetailDto createNotice(Long organizationId, Long writerId, BoardPostReq.CreateNoticeDto req) {
        Organization organization = organizationRepository.findById(organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "조직을 찾을 수 없습니다."));
        BoardPost post = BoardPost.createNotice(organization, getWriter(writerId), req.title(), req.content(), req.pinned());
        return new BoardPostRes.DetailDto(boardPostRepository.save(post));
    }

    // 공지사항 목록
    public PageResponse<BoardPostRes.ListDto> searchNotices(Long organizationId, BoardPostReq.NoticeSearchDto searchDto, Pageable pageable) {
        if (pageable.getSort().isUnsorted()) {
            pageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                    Sort.by(Sort.Direction.DESC, "createdAt"));
        }
        Page<BoardPost> page = boardPostRepository.searchPage(organizationId, BoardPostType.NOTICE,
                null, null, null, searchDto.keyword(), pageable);
        return PageResponse.from(page.map(BoardPostRes.ListDto::new));
    }

    // 공지사항 고정
    public List<BoardPostRes.ListDto> findPinnedNotices(Long organizationId) {
        return boardPostRepository.findPinned(organizationId, BoardPostType.NOTICE).stream()
                .map(BoardPostRes.ListDto::new)
                .toList();
    }

    // 공지사항 상세
    public BoardPostRes.DetailDto findNotice(Long organizationId, Long id) {
        return new BoardPostRes.DetailDto(getNotice(organizationId, id));
    }

    // 공지사항 수정
    @Transactional
    public BoardPostRes.DetailDto updateNotice(Long organizationId, Long id, BoardPostReq.UpdateNoticeDto req) {
        BoardPost post = getNotice(organizationId, id);
        post.updateNotice(req.title(), req.content(), req.pinned());
        boardPostRepository.flush();
        return new BoardPostRes.DetailDto(post);
    }

    // 공지사항 삭제
    @Transactional
    public void deleteNotice(JwtPrincipal principal, Long id) {
        BoardPost post = getNotice(principal.organizationId(), id);
        boardPostRepository.delete(post);
        publishAudit(principal, "NOTICE_DELETED", post.getId(), deletedSummary(post));
    }

    // 지운 글은 다시 조회할 수 없으므로 작성자와 제목을 남긴다. (제목 200자까지라 255자를 넘지 않는다)
    private String deletedSummary(BoardPost post) {
        return "작성자 " + post.getWriter().getId() + ", 제목: " + post.getTitle();
    }

    // ===========================================
    // 인수인계
    // ===========================================

    private BoardPost getHandover(Long organizationId, Long id) {
        return boardPostRepository.findByIdAndOrganizationIdAndPostType(id, organizationId, BoardPostType.HANDOVER)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "인수인계 글을 찾을 수 없습니다."));
    }

    // 작성자 또는 ORG_ADMIN 만 통과
    private void checkWriterOrAdmin(BoardPost post, JwtPrincipal principal) {
        boolean isAdmin = principal.authorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ORG_ADMIN"));

        if (!post.isWrittenBy(principal.userId()) && !isAdmin) {
            throw new ApiException(ErrorCode.FORBIDDEN, "작성자 또는 관리자만 할 수 있습니다.");
        }
    }

    // 인수인계 작성
    @Transactional
    public BoardPostRes.DetailDto createHandover(Long organizationId, Long writerId, BoardPostReq.CreateHandoverDto req) {
        Organization organization = organizationRepository.findById(organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "조직을 찾을 수 없습니다."));
        BoardPost post = BoardPost.createHandover(organization, getWriter(writerId), req.category(), req.title(), req.content());
        return new BoardPostRes.DetailDto(boardPostRepository.save(post));
    }

    // 인수인계 목록
    public PageResponse<BoardPostRes.ListDto> searchHandovers(Long organizationId, BoardPostReq.HandoverSearchDto searchDto, Pageable pageable) {
        if (pageable.getSort().isUnsorted()) {
            pageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                    Sort.by(Sort.Direction.DESC, "createdAt"));
        }
        Page<BoardPost> page = boardPostRepository.searchPage(organizationId, BoardPostType.HANDOVER,
                searchDto.category(), searchDto.status(), searchDto.writerId(), searchDto.keyword(), pageable);
        return PageResponse.from(page.map(BoardPostRes.ListDto::new));
    }

    // 인수인계 상세
    public BoardPostRes.DetailDto findHandover(Long organizationId, Long id) {
        return toHandoverDetail(getHandover(organizationId, id));
    }

    // 글에 댓글 목록(최신순)을 붙인다. 조직 확인을 마친 글만 넘긴다.
    private BoardPostRes.DetailDto toHandoverDetail(BoardPost post) {
        List<BoardCommentRes.ListDto> comments = boardCommentRepository.findComments(post.getId())
                .stream().map(BoardCommentRes.ListDto::new).toList();
        return new BoardPostRes.DetailDto(post, comments);
    }

    // 인수인계 수정
    @Transactional
    public BoardPostRes.DetailDto updateHandover(JwtPrincipal principal, Long id, BoardPostReq.UpdateHandoverDto req) {
        BoardPost post = getHandover(principal.organizationId(), id);
        checkWriterOrAdmin(post, principal);
        post.updateHandover(req.category(), req.title(), req.content());
        boardPostRepository.flush();
        return toHandoverDetail(post);
    }

    // 인수인계 삭제
    @Transactional
    public void deleteHandover(JwtPrincipal principal, Long id) {
        BoardPost post = getHandover(principal.organizationId(), id);
        checkWriterOrAdmin(post, principal);
        boardCommentRepository.deleteByPostId(post.getId());
        boardPostRepository.delete(post);
        publishAudit(principal, "HANDOVER_DELETED", post.getId(), deletedSummary(post));
    }

    // 처리 상태 변경
    @Transactional
    public BoardPostRes.DetailDto changeStatus(JwtPrincipal principal, Long id, BoardPostReq.StatusDto req) {
        BoardPost post = getHandover(principal.organizationId(), id);
        BoardPostStatus before = post.getStatus();
        post.changeStatus(req.status());
        boardPostRepository.flush();
        // 같은 상태로 다시 요청하면 바뀐 것이 없으므로 남기지 않는다.
        if (before != post.getStatus()) {
            publishAudit(principal, "HANDOVER_STATUS_CHANGED", post.getId(),
                    "처리 상태: " + before + " → " + post.getStatus());
        }
        return toHandoverDetail(post);
    }
}
