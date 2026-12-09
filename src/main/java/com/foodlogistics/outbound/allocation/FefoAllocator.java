package com.foodlogistics.outbound.allocation;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/*
 * FEFO 할당 계산기 (이슈 #6). DB나 재고를 직접 건드리지 않고 계산만 한다.
 *
 * 규칙
 * - 판정 기준일(baseDate)은 출고 요청일이다. 오늘은 유효해도 출고 요청일에 기준 미달이면 제외한다.
 * - 출고 가능 LOT: 유통기한 - 기준일 >= minShippableDays. 유통기한이 기준일보다 이르면 만료로 제외한다.
 * - 가용 수량이 0 이하인 후보는 제외한다. 제외된 LOT의 실물 수량은 유지된다. (폐기는 #12)
 * - 유통기한 오름차순으로 할당한다. 같으면 LOT id, 위치 재고 id 순이다.
 * - LOT별로 분할 할당하고, 가용 수량을 넘겨 할당하지 않는다. 부족분은 shortage로 돌려준다.
 */
// TODO [#6] minShippableDays가 0일 때(유통기한 당일 출고 허용)의 의미를 이 이슈에서 확정한다.
//   지금은 아래에서 최소 1일로 보정해 당일 출고를 허용하지 않는다. 확정되면 보정 여부를 바꾼다.
public class FefoAllocator {

    // 입력: 할당 후보 재고 (LOT·위치 단위)
    public record Candidate(Long inventoryBalanceId, Long inventoryLotId, LocalDate expirationDate, int shippableQty) { }

    // 출력: 후보 하나에서 가져갈 배정 수량
    public record Pick(Long inventoryBalanceId, Long inventoryLotId, int quantity) { }

    // 결과: 배정 목록 + 부족 수량(shortage)
    public record Result(List<Pick> picks, int shortage) { }

    // 분할 할당
    public Result allocate(int requestedQty, List<Candidate> candidates, LocalDate baseDate, int minShippableDays) {
        if (requestedQty < 0) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "요청 수량은 음수일 수 없습니다.");
        }
        if (requestedQty == 0) {
            return new Result(List.of(), 0);
        }

        int requiredDays = Math.max(minShippableDays, 1);
        List<Candidate> available = candidates.stream()
                .filter(candidate -> candidate.shippableQty() > 0)
                .filter(candidate -> ChronoUnit.DAYS.between(baseDate, candidate.expirationDate()) >= requiredDays)
                .sorted(Comparator.comparing(Candidate::expirationDate)
                        .thenComparing(Candidate::inventoryLotId)
                        .thenComparing(Candidate::inventoryBalanceId))
                .toList();

        List<Pick> picks = new ArrayList<>();
        int remaining = requestedQty;
        for (Candidate c : available) {
            if (remaining == 0) {
                break;
            }
            int quantity = Math.min(remaining, c.shippableQty());
            picks.add(new Pick(c.inventoryBalanceId(), c.inventoryLotId(), quantity));
            remaining -= quantity;
        }

        return new Result(picks, remaining);
    }
}
