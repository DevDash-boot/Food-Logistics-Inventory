package com.foodlogistics.dashboard;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;

// 메인 화면과 대시보드의 재고 요약
@RestController
@RequiredArgsConstructor
public class StockSummaryController {

    private final StockSummaryRepository stockSummaryRepository;
    private final Clock clock;

    // 조직 전체 재고 합계
    @GetMapping("/api/dashboard/stock-summary")
    public ResponseEntity<ApiResponse<StockSummaryRes>> stockSummary(@AuthenticationPrincipal JwtPrincipal principal) {
        return ApiResponse.ok(stockSummaryRepository.summarize(principal.organizationId(), LocalDate.now(clock)));
    }
}
