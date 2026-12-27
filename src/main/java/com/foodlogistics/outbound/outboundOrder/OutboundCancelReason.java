package com.foodlogistics.outbound.outboundOrder;

// 출고 요청 취소 사유
public enum OutboundCancelReason {
    CUSTOMER_REQUEST,   // 출고처 요청
    DUPLICATE_ORDER,    // 중복 요청
    WRONG_ENTRY,        // 입력 오류
    OUT_OF_STOCK,       // 재고 부족
    OTHER               // 기타, 메모 필수
}
