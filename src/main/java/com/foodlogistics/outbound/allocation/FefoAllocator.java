package com.foodlogistics.outbound.allocation;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

// FEFO 할당 계산기
public class FefoAllocator {

    // 입력: 할당 후보 재고 (LOT·위치 단위)
    public record Candidate(Long inventoryBalanceId, Long inventoryLotId, LocalDate expirationDate, int shippableQty,
                            String locationCode) { }

    // 출력: 후보 하나에서 가져갈 배정 수량과 근거
    public record Pick(Long inventoryBalanceId, Long inventoryLotId, LocalDate expirationDate, int fefoRank, long remainingDays, int quantity) { }

    // 결과: 배정 목록 + 부족 수량(shortage)
    public record Result(List<Pick> picks, int shortage) { }

    // 출고 가능 판정
    public static boolean isEligible(Candidate candidate, LocalDate baseDate, int minShippableDays) {
        return candidate.shippableQty() > 0
                && remainingDays(baseDate, candidate.expirationDate()) >= Math.max(minShippableDays, 0);
    }

    // 출고 가능 수량
    public static int shippableQuantity(List<Candidate> candidates, LocalDate baseDate, int minShippableDays) {
        return candidates.stream()
                .filter(candidate -> isEligible(candidate, baseDate, minShippableDays))
                .mapToInt(Candidate::shippableQty)
                .sum();
    }

    // 분할 할당
    public Result allocate(int requestedQty, List<Candidate> candidates, LocalDate baseDate, int minShippableDays) {
        if (requestedQty < 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "요청 수량은 음수일 수 없습니다.");
        }
        if (requestedQty == 0) {
            return new Result(List.of(), 0);
        }
        // 소비기한, 입고, 보관 위치 순
        List<Candidate> available = candidates.stream()
                .filter(candidate -> isEligible(candidate, baseDate, minShippableDays))
                .sorted(Comparator.comparing(Candidate::expirationDate)
                        .thenComparing(Candidate::inventoryLotId)
                        .thenComparing(Candidate::locationCode, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(Candidate::inventoryBalanceId))
                .toList();

        List<Pick> picks = new ArrayList<>();
        int remaining = requestedQty;
        for (int i = 0; i < available.size() && remaining > 0; i++) {
            Candidate c = available.get(i);
            int quantity = Math.min(remaining, c.shippableQty());
            picks.add(new Pick(c.inventoryBalanceId(), c.inventoryLotId(), c.expirationDate(),
                    i + 1, remainingDays(baseDate, c.expirationDate()), quantity));
            remaining -= quantity;
        }

        return new Result(picks, remaining);
    }

    // 기준일부터 유통기한까지 남은 일수
    public static long remainingDays(LocalDate baseDate, LocalDate expirationDate) {
        return ChronoUnit.DAYS.between(baseDate, expirationDate);
    }
}
