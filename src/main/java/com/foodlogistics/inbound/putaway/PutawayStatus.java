package com.foodlogistics.inbound.putaway;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum PutawayStatus {
    PENDING("적치 대기") ,
    IN_PROGRESS("적치 진행 중") ,
    COMPLETED("적치 완료") ,
    ON_HOLD("적치 보류") ,
    CANCELLED("적치 취소");

    private final String msg;
}
