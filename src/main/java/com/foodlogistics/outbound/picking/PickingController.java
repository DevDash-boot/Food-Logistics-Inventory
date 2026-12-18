package com.foodlogistics.outbound.picking;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.common.web.AllowedSort;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;


@RestController
@RequiredArgsConstructor
public class PickingController {
    private final PickingService pickingService;

    // 피킹 작업 목록
    @GetMapping("/api/picking-tasks")
    public ResponseEntity<ApiResponse<PageResponse<PickingRes.PickingTaskDto>>> search(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(required = false) PickingStatus status,
            @RequestParam(required = false) Long outboundOrderId,
            @ParameterObject @AllowedSort({"id"}) Pageable pageable) {
        PageResponse<PickingRes.PickingTaskDto> res = pickingService
                .search(principal.organizationId(), status, outboundOrderId, pageable);
        return ApiResponse.ok(res);
    }

    // 작업자별 피킹 생산성 (완료일 기준 기간, 선택)
    @GetMapping("/api/picking-tasks/productivity")
    public ResponseEntity<ApiResponse<List<PickingRes.ProductivityDto>>> productivity(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(pickingService.productivity(principal.organizationId(), from, to));
    }

    // 생산성 일자별 추이 (완료일 기준 기간 필수, 작업자는 선택)
    @GetMapping("/api/picking-tasks/productivity/daily")
    public ResponseEntity<ApiResponse<List<PickingRes.DailyProductivityDto>>> dailyProductivity(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long assigneeId) {
        return ApiResponse.ok(pickingService.dailyProductivity(principal.organizationId(), from, to, assigneeId));
    }

    // 부족 사유 통계
    @GetMapping("/api/picking-tasks/short-reasons")
    public ResponseEntity<ApiResponse<List<PickingRes.ShortReasonDto>>> shortReason(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        List<PickingRes.ShortReasonDto> res = pickingService.shortReasons(principal.organizationId(), from, to);
        return ApiResponse.ok(res);
    }

    // 피킹 시작
    @PostMapping("/api/picking-tasks/{id}/start")
    public ResponseEntity<ApiResponse<PickingRes.PickingTaskDto>> start(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id) {
        PickingRes.PickingTaskDto res = pickingService.start(principal.organizationId(), principal.userId(), id);
        return ApiResponse.ok(res);
    }

    // 피킹 완료
    @PostMapping("/api/picking-tasks/{id}/complete")
    public ResponseEntity<ApiResponse<PickingRes.PickingTaskDto>> complete(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody PickingReq.CompleteDto completeDto) {
        PickingRes.PickingTaskDto res = pickingService
                .complete(principal.organizationId(), principal.userId(), id, completeDto);
        return ApiResponse.ok(res);
    }

    // 피킹 담당자 변경 (진행 중인 작업, 관리자만)
    @PatchMapping("/api/picking-tasks/{id}/assignee")
    public ResponseEntity<ApiResponse<PickingRes.PickingTaskDto>> assignee(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody PickingReq.ReassignDto reassignDto) {
        PickingRes.PickingTaskDto res = pickingService.reassign(principal.organizationId(), principal.userId(),
                id, reassignDto.assigneeId());
        return ApiResponse.ok(res);
    }
}
