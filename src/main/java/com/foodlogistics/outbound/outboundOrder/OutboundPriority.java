package com.foodlogistics.outbound.outboundOrder;

// 출고 우선순위. 피킹 목록은 HIGH → NORMAL → LOW 순으로 보여 준다. (HIGH는 화면에서 긴급으로 표시한다)
public enum OutboundPriority {
    HIGH,   // 상
    NORMAL, // 중 (기본값)
    LOW     // 하
}
