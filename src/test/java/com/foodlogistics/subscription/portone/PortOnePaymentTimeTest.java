package com.foodlogistics.subscription.portone;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class PortOnePaymentTimeTest {

    @Test
    void convertsUtcPaymentTimeToKoreanTime() {
        OffsetDateTime paidAt =
                OffsetDateTime.parse("2026-12-23T00:00:00Z");

        assertThat(PortOneRestClientGateway.toKoreaLocalDateTime(paidAt))
                .isEqualTo(LocalDateTime.of(2026, 12, 23, 9, 0));
    }

    @Test
    void preservesKoreanPaymentTime() {
        OffsetDateTime paidAt =
                OffsetDateTime.parse("2026-12-23T09:00:00+09:00");

        assertThat(PortOneRestClientGateway.toKoreaLocalDateTime(paidAt))
                .isEqualTo(LocalDateTime.of(2026, 12, 23, 9, 0));
    }

    @Test
    void preservesNullPaymentTime() {
        assertThat(PortOneRestClientGateway.toKoreaLocalDateTime(null))
                .isNull();
    }
}