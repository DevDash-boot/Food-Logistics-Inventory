package com.foodlogistics.outbound.outboundOrder;

// 출고 납기 조회 조건, 출고 완료와 취소 요청은 제외
public enum OutboundDueFilter {
    OVERDUE,    // 오늘 이전
    TODAY,      // 오늘
    SOON        // 내일로부터 3일 안
}
