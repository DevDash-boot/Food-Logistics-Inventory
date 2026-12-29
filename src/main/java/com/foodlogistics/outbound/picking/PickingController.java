package com.foodlogistics.outbound.picking;

import com.foodlogistics.outbound.outboundOrder.OutboundPriority;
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
            @RequestParam(required = false) OutboundPriority priority,
            @RequestParam(defaultValue = "false") boolean byNumber,
            @ParameterObject @AllowedSort({"id"}) Pageable pageable) {
        PageResponse<PickingRes.PickingTaskDto> res = pickingService
                .search(principal.organizationId(), status, outboundOrderId, priority, byNumber, pageable);
        return ApiResponse.ok(res);
    }

    // 작업자별 피킹 생산성
    @GetMapping("/api/picking-tasks/productivity")
    public ResponseEntity<ApiResponse<List<PickingRes.ProductivityDto>>> productivity(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(pickingService.productivity(principal.organizationId(), from, to));
    }

    // 생산성 일자별 추이
    @GetMapping("/api/picking-tasks/productivity/daily")
    public ResponseEntity<ApiResponse<List<PickingRes.DailyProductivityDto>>> dailyProductivity(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Long assigneeId) {
        return ApiResponse.ok(pickingService.dailyProductivity(principal.organizationId(), from, to, assigneeId));
    }

    // 오래 방치된 진행 중 작업
    @GetMapping("/api/picking-tasks/stalled")
    public ResponseEntity<ApiResponse<List<PickingRes.StalledTaskDto>>> stalled(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(defaultValue = "60") int minutes) {
        return ApiResponse.ok(pickingService.stalledTasks(principal.organizationId(), minutes));
    }

    // 평균보다 오래 걸려 완료한 작업
    @GetMapping("/api/picking-tasks/slow")
    public ResponseEntity<ApiResponse<List<PickingRes.SlowTaskDto>>> slow(
            @AuthenticationPrincipal JwtPrincipal principal,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "2.0") double factor) {
        return ApiResponse.ok(pickingService.slowTasks(principal.organizationId(), from, to, factor));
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

    // 덜 담은 뒤 아직 실사하지 않은 재고
    @GetMapping("/api/picking-tasks/short-stocks")
    public ResponseEntity<ApiResponse<List<PickingRes.ShortStockDto>>> shortStocks(
            @AuthenticationPrincipal JwtPrincipal principal) {
        return ApiResponse.ok(pickingService.shortStocks(principal.organizationId()));
    }

    // 담당자 선택
    @GetMapping("/api/picking-tasks/assignees")
    public ResponseEntity<ApiResponse<List<PickingRes.AssigneeDto>>> assignees(
            @AuthenticationPrincipal JwtPrincipal principal){
        List<PickingRes.AssigneeDto> res = pickingService.assignees(principal.organizationId());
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

    // 피킹 담당자 변경
    @PatchMapping("/api/picking-tasks/{id}/assignee")
    public ResponseEntity<ApiResponse<PickingRes.PickingTaskDto>> assignee(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody PickingReq.ReassignDto reassignDto) {
        PickingRes.PickingTaskDto res = pickingService.reassign(principal.organizationId(), principal.userId(),
                id, reassignDto.assigneeId());
        return ApiResponse.ok(res);
    }

    // 보류 해제
    @PostMapping("/api/picking-tasks/{id}/resume")
    public ResponseEntity<ApiResponse<PickingRes.PickingTaskDto>> resume(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id) {
        PickingRes.PickingTaskDto res = pickingService.resume(principal.organizationId(), principal.userId(), id);
        return ApiResponse.ok(res);
    }
}
