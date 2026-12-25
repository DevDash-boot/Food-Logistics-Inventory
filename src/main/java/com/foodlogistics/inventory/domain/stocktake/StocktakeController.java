package com.foodlogistics.inventory.domain.stocktake;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.ApiResponse;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.stocktake.dto.StocktakeRequest;
import com.foodlogistics.inventory.domain.stocktake.dto.StocktakeResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class StocktakeController {

    private final StocktakeService stocktakeService;

    //    실사 작업 등록
    @PostMapping("/api/stocktakes")
    public ResponseEntity<ApiResponse<StocktakeResponse.AddStocktake>> addStocktake(
            @Valid @RequestBody StocktakeRequest.AddStocktake addStocktake,
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal
    ) {
        Stocktake stocktake = stocktakeService.addStocktake(
                jwtPrincipal.organizationId(),
                addStocktake
        );

        return ApiResponse.created(
                StocktakeResponse.AddStocktake.from(stocktake)
        );
    }

    // 로그인한 조직의 실사 목록 조회
    @GetMapping("/api/stocktakes")
    public ResponseEntity<ApiResponse<PageResponse<StocktakeResponse.ListItem>>> getStocktakes(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @RequestParam(name = "page", defaultValue = "0") int page
    ) {
        if (page < 0) {
            throw new ApiException(
                    ErrorCode.INVALID_REQUEST,
                    "페이지 번호는 0 이상이어야 합니다."
            );
        }

        return ApiResponse.ok(
                stocktakeService.getStocktakes(
                        jwtPrincipal.organizationId(),
                        page
                )
        );
    }

    // 실사 상세 조회
    @GetMapping("/api/stocktakes/{id}")
    public ResponseEntity<ApiResponse<StocktakeResponse.Detail>> getStocktakeDetail(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @PathVariable("id") Long stocktakeId
    ) {
        return ApiResponse.ok(
                stocktakeService.getStocktakeDetail(
                        jwtPrincipal.organizationId(),
                        stocktakeId
                )
        );
    }

    // 실측 수량 입력 및 실사 완료 처리
    @PostMapping("/api/stocktakes/{id}/complete")
    public ResponseEntity<ApiResponse<StocktakeResponse.Detail>> completeStocktake(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @PathVariable("id") Long stocktakeId,
            @Valid @RequestBody StocktakeRequest.CompleteStocktake request
    ) {
        return ApiResponse.ok(
                stocktakeService.completeStocktake(
                        jwtPrincipal.organizationId(),
                        stocktakeId,
                        request
                )
        );
    }

    // 실사 작업 취소
    @PostMapping("/api/stocktakes/{id}/cancel")
    public ResponseEntity<ApiResponse<StocktakeResponse.ListItem>> cancelStocktake(
            @AuthenticationPrincipal JwtPrincipal jwtPrincipal,
            @PathVariable("id") Long stocktakeId
    ) {
        return ApiResponse.ok(
                stocktakeService.cancelStocktake(
                        jwtPrincipal.organizationId(),
                        jwtPrincipal.userId(),
                        stocktakeId
                )
        );
    }
}
