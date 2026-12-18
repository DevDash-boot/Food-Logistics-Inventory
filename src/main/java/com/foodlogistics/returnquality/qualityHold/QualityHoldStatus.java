package com.foodlogistics.returnquality.qualityHold;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum QualityHoldStatus {
    HELD ("격리중") ,
    RELEASED("격리 해제") ,
    RETURNED_TO_SUPPLIER("거래처 반송완료") ,
    DISPOSED("폐기 완료");
    private final String msg;
}
