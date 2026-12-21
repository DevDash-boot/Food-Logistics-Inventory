package com.foodlogistics.board.handover;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.board.boardComment.BoardCommentReq;
import com.foodlogistics.board.boardComment.BoardCommentRes;
import com.foodlogistics.board.boardComment.BoardCommentService;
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

@RestController
@RequiredArgsConstructor
public class HandoverController {
    private final BoardPostService boardPostService;
    private final BoardCommentService boardCommentService;

    // 인수인계 목록
    @GetMapping("/api/handovers")
    public ResponseEntity<ApiResponse<PageResponse<BoardPostRes.ListDto>>> searchHandover(
            @AuthenticationPrincipal JwtPrincipal principal,
            @ParameterObject @ModelAttribute BoardPostReq.HandoverSearchDto searchDto,
            @ParameterObject @AllowedSort({"createdAt", "id"}) Pageable pageable) {
        PageResponse<BoardPostRes.ListDto> res = boardPostService
                .searchHandovers(principal.organizationId(), principal.userId(), searchDto, pageable);
        return ApiResponse.ok(res);
    }

    // 인수인계 상세와 댓글
    @GetMapping("/api/handovers/{id}")
    public ResponseEntity<ApiResponse<BoardPostRes.DetailDto>> detailHandover(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id) {
        BoardPostRes.DetailDto res = boardPostService.findHandover(principal.organizationId(), id);
        return ApiResponse.ok(res);
    }

    // 인수인계 작성
    @PostMapping("/api/handovers")
    public ResponseEntity<ApiResponse<BoardPostRes.DetailDto>> createHandover(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody BoardPostReq.CreateHandoverDto createHandoverDto) {
        BoardPostRes.DetailDto res = boardPostService
                .createHandover(principal.organizationId(), principal.userId(), createHandoverDto);
        return ApiResponse.created(res);
    }

    // 인수인계 수정
    @PatchMapping("/api/handovers/{id}")
    public ResponseEntity<ApiResponse<BoardPostRes.DetailDto>> updateHandover(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody BoardPostReq.UpdateHandoverDto updateHandoverDto) {
        BoardPostRes.DetailDto res = boardPostService.updateHandover(principal, id, updateHandoverDto);
        return ApiResponse.ok(res);
    }

    // 인수인계 처리 상태 변경
    @PatchMapping("/api/handovers/{id}/status")
    public ResponseEntity<ApiResponse<BoardPostRes.DetailDto>> changeStatus(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody BoardPostReq.StatusDto statusDto) {
        BoardPostRes.DetailDto res = boardPostService.changeStatus(principal, id, statusDto);
        return ApiResponse.ok(res);
    }

    // 인수인계 삭제
    @DeleteMapping("/api/handovers/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteHandover(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id) {
        boardPostService.deleteHandover(principal, id);
        return ApiResponse.ok();
    }

    // 댓글 작성
    @PostMapping("/api/handovers/{id}/comments")
    public ResponseEntity<ApiResponse<BoardCommentRes.ListDto>> createComment(
            @AuthenticationPrincipal JwtPrincipal principal, @PathVariable Long id,
            @Valid @RequestBody BoardCommentReq.CreateCommentDto createCommentDto) {
        BoardCommentRes.ListDto res = boardCommentService
                .createComment(principal.organizationId(), id, principal.userId(), createCommentDto);
        return ApiResponse.created(res);
    }

    // 댓글 수정
    @PatchMapping("/api/handovers/{id}/comments/{commentId}")
    public ResponseEntity<ApiResponse<BoardCommentRes.ListDto>> updateComment(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id, @PathVariable Long commentId,
            @Valid @RequestBody BoardCommentReq.UpdateCommentDto updateCommentDto) {
        BoardCommentRes.ListDto res = boardCommentService.updateComment(principal, id, commentId, updateCommentDto);
        return ApiResponse.ok(res);
    }

    // 댓글 삭제
    @DeleteMapping("/api/handovers/{id}/comments/{commentId}")
    public ResponseEntity<ApiResponse<Void>> deleteComment(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id, @PathVariable Long commentId) {
        boardCommentService.deleteComment(principal, id, commentId);
        return ApiResponse.ok();
    }
}
