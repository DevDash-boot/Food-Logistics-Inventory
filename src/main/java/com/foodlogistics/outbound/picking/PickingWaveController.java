package com.foodlogistics.outbound.picking;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class PickingWaveController {
    private final PickingWaveService pickingWaveService;

    // 묶기
    @PostMapping("/api/picking-waves")
    public ResponseEntity<ApiResponse<PickingWaveRes.WaveDto>> create(
            @AuthenticationPrincipal JwtPrincipal principal,
            @Valid @RequestBody PickingWaveReq.CreateDto createDto) {
        PickingWaveRes.WaveDto res = pickingWaveService.create(principal.organizationId(), principal.userId(), createDto);
        return ApiResponse.created(res);
    }

    // 묶음 조회
    @GetMapping("/api/picking-waves/{id}")
    public ResponseEntity<ApiResponse<PickingWaveRes.WaveDto>> search(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id) {
        PickingWaveRes.WaveDto res = pickingWaveService.search(principal.organizationId(), id);
        return ApiResponse.ok(res);
    }

    // 묶음 시작
    @PostMapping("/api/picking-waves/{id}/start")
    public ResponseEntity<ApiResponse<PickingWaveRes.WaveDto>> start(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id) {
        PickingWaveRes.WaveDto res = pickingWaveService.start(principal.organizationId(), principal.userId(), id);
        return ApiResponse.ok(res);
    }

    // 묶음 완료
    @PostMapping("/api/picking-waves/{id}/complete")
    public ResponseEntity<ApiResponse<PickingWaveRes.WaveDto>> complete(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id,
            @Valid @RequestBody PickingWaveReq.CompleteDto completeDto) {
        PickingWaveRes.WaveDto res = pickingWaveService.complete(principal.organizationId(),
                principal.userId(), id, completeDto);
        return ApiResponse.ok(res);
    }

    // 묶음에서 빼기
    @DeleteMapping("/api/picking-waves/{id}/tasks/{taskId}")
    public ResponseEntity<ApiResponse<PickingWaveRes.WaveDto>> delete(
            @AuthenticationPrincipal JwtPrincipal principal,
            @PathVariable Long id, @PathVariable Long taskId) {
        PickingWaveRes.WaveDto res = pickingWaveService.delete(principal.organizationId(),
                principal.userId(), id, taskId);
        return ApiResponse.ok(res);
    }
}