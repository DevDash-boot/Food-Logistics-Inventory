package com.foodlogistics.inbound.inbound_order;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum InboundInspectionResult {
    PASSED("검수 통과") ,
    FAILED("검수 불합격") ,
    PARTIAL_PASS("부분 합격");

    private final String msg;
}
