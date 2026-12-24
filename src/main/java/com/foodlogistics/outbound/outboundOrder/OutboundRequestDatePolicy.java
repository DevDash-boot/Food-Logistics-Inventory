package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

// 출고 요청일 규칙: 조직의 당일 출고 마감 시각 전 신청은 오늘부터, 마감 시각부터는 내일부터
public final class OutboundRequestDatePolicy {

    // 재고 판정 기준일, 지난 요청일 대신 오늘
    public static LocalDate stockBaseDate(LocalDate requestedDate, LocalDate today) {
        return requestedDate.isBefore(today) ? today : requestedDate;
    }

    private OutboundRequestDatePolicy() {}

    // 신청 시각 기준으로 요청할 수 있는 가장 이른 출고일
    public static LocalDate earliestRequestDate(LocalDateTime now, LocalTime cutoff) {
        LocalDate today = now.toLocalDate();
        return now.toLocalTime().isBefore(cutoff) ? today : today.plusDays(1);
    }

    // 요청일이 가장 이른 출고일보다 이르면 거부한다
    public static void validate(LocalDateTime requestedDate, LocalDateTime now, LocalTime cutoff) {
        LocalDate earliest = earliestRequestDate(now, cutoff);
        if (requestedDate.toLocalDate().isBefore(earliest)) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED,
                    "출고 요청일은 " + earliest + " 이후여야 합니다.");
        }
    }
}
