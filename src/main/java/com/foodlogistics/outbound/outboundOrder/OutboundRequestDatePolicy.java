package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

// 출고 요청일 규칙: 오전 12시 이전에 신청하면 당일 출고 요청 가능, 12시 이후에 신청하면 내일부터 요청할 수 있다.
public final class OutboundRequestDatePolicy {

    // 재고 판정 기준일, 지난 요청일 대신 오늘
    public static LocalDate stockBaseDate(LocalDate requestedDate, LocalDate today) {
        return requestedDate.isBefore(today) ? today : requestedDate;
    }

    private static final LocalTime CUTOFF = LocalTime.NOON;

    private OutboundRequestDatePolicy() {}

    // 신청 시각 기준으로 요청할 수 있는 가장 이른 출고일
    public static LocalDate earliestRequestDate(LocalDateTime now) {
        LocalDate today = now.toLocalDate();
        return now.toLocalTime().isBefore(CUTOFF) ? today : today.plusDays(1);
    }

    // 요청일이 가장 이른 출고일보다 이르면 거부한다
    public static void validate(LocalDateTime requestedDate, LocalDateTime now) {
        LocalDate earliest = earliestRequestDate(now);
        if (requestedDate.toLocalDate().isBefore(earliest)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED,
                    "출고 요청일은 " + earliest + " 이후여야 합니다.");
        }
    }
}
