package com.foodlogistics.dashboard;

// 조직 전체 재고 수량. expiredRows는 만료 수량이 남은 재고 행 수
public record StockSummaryRes(Long total, Long available, Long allocated, Long quarantined,
                              Long expired, Long expiredRows) {
}
