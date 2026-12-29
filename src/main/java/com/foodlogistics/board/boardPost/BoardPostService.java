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
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BoardPostService {
    private static final int DEFAULT_STALE_DAYS = 3;  // 응답에서 오래 열림으로 표시하는 기본 일수

    private final BoardPostRepository boardPostRepository;
    private final OrganizationRepository organizationRepository;
    private final BoardCommentRepository boardCommentRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final UserRepository userRepository;
    private final Clock outboundClock;
    private final OutboundOrderRepository outboundOrderRepository;

    private User getWriter(Long writerId) {
        return userRepository.findById(writerId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND_USER));
    }

    // 공지 등록·수정·삭제, 인수인계 상태 변경·삭제의 감사 로그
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
    public BoardPostRes.DetailDto createNotice(JwtPrincipal principal, BoardPostReq.CreateNoticeDto req) {
        Organization organization = organizationRepository.findById(principal.organizationId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "조직을 찾을 수 없습니다."));
        BoardPost post = boardPostRepository.save(BoardPost.createNotice(organization, getWriter(principal.userId()),
                req.title(), req.content(), req.pinned(), req.displayStartDate(), req.displayEndDate()));
        post.changeTargetPart(req.category());
        publishAudit(principal, "NOTICE_CREATED", post.getId(), "제목: " + post.getTitle());
        return new BoardPostRes.DetailDto(post);
    }

    // 공지사항 목록
    public PageResponse<BoardPostRes.ListDto> searchNotices(Long organizationId, BoardPostReq.NoticeSearchDto searchDto, Pageable pageable) {
        if (pageable.getSort().isUnsorted()) {
            pageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                    Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        }
        Page<BoardPost> page = boardPostRepository.searchPage(organizationId, BoardPostType.NOTICE,
                null, null, null, searchDto.keyword(), null, pageable);
        return PageResponse.from(page.map(BoardPostRes.ListDto::new));
    }

    // 공지사항 고정, 오늘이 노출 기간 안인 공지만
    public List<BoardPostRes.ListDto> findPinnedNotices(Long organizationId) {
        LocalDate today = LocalDate.now(outboundClock);
        return boardPostRepository.findPinned(organizationId, BoardPostType.NOTICE, today).stream()
                .map(BoardPostRes.ListDto::new)
                .toList();
    }

    // 공지사항 상세
    public BoardPostRes.DetailDto findNotice(Long organizationId, Long id) {
        return new BoardPostRes.DetailDto(getNotice(organizationId, id));
    }

    // 공지사항 수정
    @Transactional
    public BoardPostRes.DetailDto updateNotice(JwtPrincipal principal, Long id, BoardPostReq.UpdateNoticeDto req) {
        BoardPost post = getNotice(principal.organizationId(), id);
        List<String> changed = changedItems(post, req);
        post.updateNotice(req.title(), req.content(), req.pinned(), req.displayStartDate(), req.displayEndDate());
        post.changeTargetPart(req.category());
        boardPostRepository.flush();
        // 바뀐 내용이 없는 저장은 제외
        if (!changed.isEmpty()) {
            publishAudit(principal, "NOTICE_UPDATED", post.getId(),
                    "변경: " + String.join(", ", changed) + " / 제목: " + post.getTitle());
        }
        return new BoardPostRes.DetailDto(post);
    }

    // 수정 요청으로 달라지는 공지 항목
    private List<String> changedItems(BoardPost post, BoardPostReq.UpdateNoticeDto req) {
        List<String> changed = new ArrayList<>();
        if (!post.getTitle().equals(req.title())) {
            changed.add("제목");
        }
        if (!post.getContent().equals(req.content())) {
            changed.add("본문");
        }
        if (post.isPinned() != req.pinned()) {
            changed.add("고정 여부");
        }
        if (!Objects.equals(post.getDisplayStartDate(), req.displayStartDate())
                || !Objects.equals(post.getDisplayEndDate(), req.displayEndDate())) {
            changed.add("노출 기간");
        }
        return changed;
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

    // 연결할 출고 요청이 같은 조직에 있는지 확인, 번호가 없으면 건너뜀
    private void checkOutboundOrder(Long organizationId, Long outboundOrderId) {
        if (outboundOrderId != null
                && !outboundOrderRepository.existsByIdAndOrganizationId(outboundOrderId, organizationId)) {
            throw new ApiException(ErrorCode.NOT_FOUND, "출고 요청을 찾을 수 없습니다.");
        }
    }

    // 인수인계 작성
    @Transactional
    public BoardPostRes.DetailDto createHandover(Long organizationId, Long writerId, BoardPostReq.CreateHandoverDto req) {
        Organization organization = organizationRepository.findById(organizationId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "조직을 찾을 수 없습니다."));
        BoardPost post = BoardPost.createHandover(organization, getWriter(writerId), req.category(), req.title(),
                req.content(), req.outboundOrderId());
        checkOutboundOrder(organizationId, req.outboundOrderId());
        return new BoardPostRes.DetailDto(boardPostRepository.save(post));
    }

    // 인수인계 목록
    public PageResponse<BoardPostRes.ListDto> searchHandovers(Long organizationId, Long userId,
                                                              BoardPostReq.HandoverSearchDto searchDto, Pageable pageable) {
        if (pageable.getSort().isUnsorted()) {
            pageable = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                    Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        }
        // mine이 true면 요청의 writerId는 무시하고 로그인 사용자의 글만 조회
        Long writerId = Boolean.TRUE.equals(searchDto.mine()) ? userId : searchDto.writerId();
        // staleDays가 있으면 처리 전 글 중 그 일수 이상 지난 글만 조회
        BoardPostStatus status = searchDto.status();
        LocalDateTime createdBefore = null;
        if (searchDto.staleDays() != null) {
            if (searchDto.staleDays() < 0) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "staleDays는 0 이상이어야 합니다.");
            }
            status = BoardPostStatus.OPEN;
            createdBefore = staleLine(searchDto.staleDays());
        }
        // 응답의 stale 표시 기준은 요청한 staleDays, 없으면 기본 일수
        LocalDateTime staleLine = createdBefore != null ? createdBefore : staleLine(DEFAULT_STALE_DAYS);
        Page<BoardPost> page = boardPostRepository.searchPage(organizationId, BoardPostType.HANDOVER,
                searchDto.category(), status, writerId, searchDto.keyword(), createdBefore, pageable);
        return PageResponse.from(page.map(post -> new BoardPostRes.ListDto(post, staleLine)));
    }

    // 지금부터 days일 전 시각
    private LocalDateTime staleLine(int days) {
        return LocalDateTime.now(outboundClock).minusDays(days);
    }

    // 인수인계 상세
    public BoardPostRes.DetailDto findHandover(Long organizationId, Long id) {
        return toHandoverDetail(getHandover(organizationId, id));
    }

    // 글에 댓글 목록(최신순)을 붙인다. 조직 확인을 마친 글만 넘긴다.
    private BoardPostRes.DetailDto toHandoverDetail(BoardPost post) {
        List<BoardCommentRes.ListDto> comments = boardCommentRepository.findComments(post.getId())
                .stream().map(BoardCommentRes.ListDto::new).toList();
        return new BoardPostRes.DetailDto(post, comments, staleLine(DEFAULT_STALE_DAYS));
    }

    // 인수인계 수정
    @Transactional
    public BoardPostRes.DetailDto updateHandover(JwtPrincipal principal, Long id, BoardPostReq.UpdateHandoverDto req) {
        BoardPost post = getHandover(principal.organizationId(), id);
        checkWriterOrAdmin(post, principal);
        post.updateHandover(req.category(), req.title(), req.content(), req.outboundOrderId());
        checkOutboundOrder(principal.organizationId(), req.outboundOrderId());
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
