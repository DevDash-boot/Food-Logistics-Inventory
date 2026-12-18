package com.foodlogistics.inbound.inbound_order;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum InboundStatus {
    REQUESTED("입고요청 등록"),
    INSPECTING("검수 중") ,
    PASSED("검수 통과") ,
    PARTIAL_PASSED("검수 부분통과") ,
    FAILED("검수 실패") ,
    PUTAWAY_PENDING("적치 대기 중") ,
    COMPLETED("입고 완료") ,
    CANCELLED("취소");

    private final String msg;
}
