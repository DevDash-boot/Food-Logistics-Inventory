package com.foodlogistics.outbound.shipment;

import com.foodlogistics.outbound.allocation.FefoAllocator;
import com.foodlogistics.outbound.allocation.TemporaryAllocationStockPort;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

// 할당용과 확정용 임시 재고가 같은 잔량에 같은 LOT 정보를 답하는지 확인한다. (#10)
class TemporaryShipmentStockPortTest {

    private final Clock clock = Clock.fixed(Instant.parse("2030-01-10T00:00:00Z"), ZoneId.of("Asia/Seoul"));

    @Test
    void 할당한_잔량은_확정_때도_같은_유통기한과_출고_기준이다() {
        var allocation = new TemporaryAllocationStockPort(clock).getCandidatesForUpdate(1L, 1L);
        var shipment = new TemporaryShipmentStockPort(clock);

        for (FefoAllocator.Candidate candidate : allocation.candidates()) {
            var lot = shipment.getLotForUpdate(1L, candidate.inventoryBalanceId());

            assertThat(lot.expirationDate()).isEqualTo(candidate.expirationDate());
            assertThat(lot.minShippableDays()).isEqualTo(allocation.minShippableDays());
        }
    }
}
