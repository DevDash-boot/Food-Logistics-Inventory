package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 출고 요청일 규칙(마감 시각 기준)을 시각을 고정해 경계 값으로 확인한다.
class OutboundRequestDatePolicyTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 7);
    private static final LocalDate TOMORROW = TODAY.plusDays(1);
    private static final LocalTime NOON = LocalTime.NOON;

    @Test
    void 오전_1159에_신청하면_오늘부터_가능하다() {
        assertThat(OutboundRequestDatePolicy.earliestRequestDate(TODAY.atTime(11, 59), NOON))
                .isEqualTo(TODAY);
    }

    @Test
    void 정오_1200에_신청하면_내일부터_가능하다() {
        assertThat(OutboundRequestDatePolicy.earliestRequestDate(TODAY.atTime(12, 0), NOON))
                .isEqualTo(TOMORROW);
    }

    @Test
    void 오후_1759와_1800에_신청해도_내일부터_가능하다() {
        assertThat(OutboundRequestDatePolicy.earliestRequestDate(TODAY.atTime(17, 59), NOON))
                .isEqualTo(TOMORROW);
        assertThat(OutboundRequestDatePolicy.earliestRequestDate(TODAY.atTime(18, 0), NOON))
                .isEqualTo(TOMORROW);
    }

    @Test
    void 자정_0000에_신청하면_오늘부터_가능하다() {
        assertThat(OutboundRequestDatePolicy.earliestRequestDate(TODAY.atStartOfDay(), NOON))
                .isEqualTo(TODAY);
    }

    @Test
    void 오전에_신청하면_오늘_요청은_통과하고_어제는_거부한다() {
        LocalDateTime now = TODAY.atTime(11, 0);

        OutboundRequestDatePolicy.validate(TODAY.atTime(9, 0), now, NOON);

        assertRejected(() -> OutboundRequestDatePolicy.validate(TODAY.minusDays(1).atTime(9, 0), now, NOON));
    }

    @Test
    void 오후에_신청하면_오늘_요청은_거부하고_내일은_통과한다() {
        LocalDateTime now = TODAY.atTime(13, 0);

        assertRejected(() -> OutboundRequestDatePolicy.validate(TODAY.atTime(9, 0), now, NOON));
        OutboundRequestDatePolicy.validate(TOMORROW.atTime(9, 0), now, NOON);
    }

    @Test
    void 마감_시각이_늦으면_오후에도_오늘부터_가능하다() {
        LocalTime cutoff = LocalTime.of(15, 0);

        assertThat(OutboundRequestDatePolicy.earliestRequestDate(TODAY.atTime(14, 59), cutoff)).isEqualTo(TODAY);
        assertThat(OutboundRequestDatePolicy.earliestRequestDate(TODAY.atTime(15, 0), cutoff)).isEqualTo(TOMORROW);
    }

    private void assertRejected(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }
}
