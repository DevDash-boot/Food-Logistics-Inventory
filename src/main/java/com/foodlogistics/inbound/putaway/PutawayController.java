package com.foodlogistics.inbound.putaway;

import com.foodlogistics.account.auth.JwtPrincipal;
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
@RequestMapping("/api/putaway-tasks")
public class PutawayController {
    private final PutawayService putawayService;

    /// 적치 작업시작 및 보류재개
    @PostMapping("/{id}/start")
    public ResponseEntity<ApiResponse<Void>> startPutaway(@AuthenticationPrincipal JwtPrincipal jwtPrincipal ,
                                                          @PathVariable("id") Long taskId){
        putawayService.startPutaway(taskId , jwtPrincipal);
        return ApiResponse.ok();
    }

    /// 적치 작업 + 모든 적재수량을 적치했다면 완료처리.
    @PostMapping("/{id}/complete")
    public ResponseEntity<ApiResponse<Void>> completePutaway(@AuthenticationPrincipal JwtPrincipal jwtPrincipal ,
                                                             @PathVariable("id") Long taskId ,
                                                             @Valid @RequestBody PutawayReq.CompletePutawayReq req){
        putawayService.completePutaway(taskId , jwtPrincipal , req);
        return ApiResponse.ok();
    }

    /// 적치 보류
    @PostMapping("/{id}/hold")
    public ResponseEntity<ApiResponse<Void>> holdPutaway(@AuthenticationPrincipal JwtPrincipal jwtPrincipal ,
                                                         @PathVariable("id") Long taskId ,
                                                         @Valid @RequestBody PutawayReq.HoldPutawayReq req){
        putawayService.holdPutaway(taskId , jwtPrincipal , req);
        return ApiResponse.ok();
    }

    /// 적치 목록 조회
    @GetMapping
    public ResponseEntity<ApiResponse<PageResponse<PutawayRes.PutawayListRes>>> putawayList(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal ,
            @RequestParam(required = false) Long orderId , @RequestParam(required = false) Long productId ,
            @RequestParam(required = false) PutawayStatus status ,
            @ParameterObject @AllowedSort({"id" , "createdAt" , "plannedQuantity" , "remainingQuantity"}) Pageable pageable){

        return ApiResponse.ok(putawayService.putawayList(jwtPrincipal , orderId , status , productId , pageable));
    }

    /// 적치 상세 조회
    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<PutawayRes.PutawayDetailRes>> putawayDetail(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal , @PathVariable("id") Long taskId){
        return ApiResponse.ok(putawayService.putawayDetail(jwtPrincipal , taskId));
    }
}
