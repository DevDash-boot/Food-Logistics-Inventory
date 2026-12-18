package com.foodlogistics.outbound.outboundOrder;

// 상태별 출고 요청 건수
public record OutboundStatusCount(OutboundStatus status, long count) { }
