package com.foodlogistics.board.notice;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.board.boardPost.BoardPostReq;
import com.foodlogistics.board.boardPost.BoardPostRes;
import com.foodlogistics.board.boardPost.BoardPostService;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.common.web.AllowedSort;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class NoticeController {
    private final BoardPostService boardPostService;

    // 공지사항 목록
    @GetMapping("/api/notices")
    public ResponseEntity<ApiResponse<PageResponse<BoardPostRes.ListDto>>> search(
            @AuthenticationPrincipal JwtPrincipal principal,
            @ParameterObject @ModelAttribute BoardPostReq.NoticeSearchDto searchDto,
            @ParameterObject @AllowedSort({"createdAt", "id"}) Pageable pageable) {
        PageResponse<BoardPostRes.ListDto> res = boardPostService
                .searchNotices(principal.organizationId(), searchDto, pageable);
        return ApiResponse.ok(res);
    }

    // 공지사항 고정
    @GetMapping("/api/notices/pinned")
    public ResponseEntity<ApiResponse<List<BoardPostRes.ListDto>>> pinned(
            @AuthenticationPrincipal JwtPrincipal principal) {
        List<BoardPostRes.ListDto> res = boardPostService.findPinnedNotices(principal.organizationId());
        return ApiResponse.ok(res);
    }

    // 공지사항 상세
    @GetMapping("/api/notices/{id}")
    public ResponseEntity<ApiResponse<BoardPostRes.DetailDto>> detail(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id) {
        BoardPostRes.DetailDto res = boardPostService.findNotice(principal.organizationId(), id);
        return ApiResponse.ok(res);
    }

    // 공지사항 작성
    @PostMapping("/api/notices")
    public ResponseEntity<ApiResponse<BoardPostRes.DetailDto>> create(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody BoardPostReq.CreateNoticeDto createNoticeDto) {
        BoardPostRes.DetailDto res = boardPostService.createNotice(principal.organizationId(),
                principal.userId(), createNoticeDto);
        return ApiResponse.created(res);
    }

    // 공지사항 수정
    @PatchMapping("/api/notices/{id}")
    public ResponseEntity<ApiResponse<BoardPostRes.DetailDto>> update(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody BoardPostReq.UpdateNoticeDto updateNoticeDto) {
        BoardPostRes.DetailDto res = boardPostService.updateNotice(principal.organizationId(), id, updateNoticeDto);
        return ApiResponse.ok(res);
    }

    // 공지사항 삭제
    @DeleteMapping("/api/notices/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id) {
        boardPostService.deleteNotice(principal, id);
        return ApiResponse.ok();
    }
}
