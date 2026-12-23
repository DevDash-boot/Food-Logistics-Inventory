package com.foodlogistics.outbound.allocation;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.outbound.allocation.FefoAllocator.Candidate;
import com.foodlogistics.outbound.allocation.FefoAllocator.Pick;
import com.foodlogistics.outbound.allocation.FefoAllocator.Result;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// FEFO 계산기 단위 테스트. DB 없이 계산만 확인한다. (이슈 #6)
// 판정 기준일(BASE)은 출고 요청일이고, 후보의 유통기한은 BASE에서 며칠 뒤인지로 표현한다.
class FefoAllocatorTest {

    private static final LocalDate BASE = LocalDate.of(2030, 1, 10);

    private final FefoAllocator allocator = new FefoAllocator();

    // 위치 재고 id, LOT id, 유통기한(BASE + 일수), 가용 수량
    private static Candidate candidate(long balanceId, long lotId, int daysFromBase, int qty) {
        return candidate(balanceId, lotId, daysFromBase, qty, null);
    }

    private static Candidate candidate(long balanceId, long lotId, int daysFromBase, int qty, String locationCode) {
        return new Candidate(balanceId, lotId, BASE.plusDays(daysFromBase), qty, locationCode);
    }

    // 배정 결과 기대값. 유통기한은 BASE + 일수, 순번은 출고 가능 후보 중 몇 번째인지, 잔여 일수는 그 일수와 같다.
    private static Pick pick(long balanceId, long lotId, int daysFromBase, int rank, int qty) {
        return new Pick(balanceId, lotId, BASE.plusDays(daysFromBase), rank, daysFromBase, qty);
    }

    private Result allocate(int requested, int minShippableDays, Candidate... candidates) {
        return allocator.allocate(requested, List.of(candidates), BASE, minShippableDays);
    }

    // ---------- 정상 ----------

    @Test
    void 두_LOT에_50개와_20개로_FEFO_분할한다() {
        Result result = allocate(70, 1,
                candidate(1, 1, 30, 50),
                candidate(2, 2, 60, 20));

        assertThat(result.picks()).containsExactly(pick(1, 1, 30, 1, 50), pick(2, 2, 60, 2, 20));
        assertThat(result.shortage()).isZero();
    }

    @Test
    void 첫_LOT_안에서_끝나면_뒤_LOT은_쓰지_않는다() {
        Result result = allocate(30, 1,
                candidate(1, 1, 30, 50),
                candidate(2, 2, 60, 20));

        assertThat(result.picks()).containsExactly(pick(1, 1, 30, 1, 30));
        assertThat(result.shortage()).isZero();
    }

    @Test
    void 입력_순서와_상관없이_유통기한_오름차순으로_할당한다() {
        Result result = allocate(60, 1,
                candidate(2, 2, 60, 20),
                candidate(1, 1, 30, 50));

        assertThat(result.picks()).containsExactly(pick(1, 1, 30, 1, 50), pick(2, 2, 60, 2, 10));
    }

    @Test
    void 유통기한이_같으면_LOT_id_다음_위치_재고_id_순으로_할당한다() {
        Result result = allocate(30, 1,
                candidate(5, 2, 30, 10),
                candidate(4, 1, 30, 10),
                candidate(3, 1, 30, 10));

        assertThat(result.picks()).extracting(Pick::inventoryBalanceId).containsExactly(3L, 4L, 5L);
    }

    @Test
    void 같은_LOT가_여러_위치에_있으면_위치_코드_순이고_코드_없는_재고는_마지막이다() {
        Result result = allocate(30, 1,
                candidate(1, 1, 30, 10, null),
                candidate(2, 1, 30, 10, "B-01"),
                candidate(3, 1, 30, 10, "A-01"));

        assertThat(result.picks()).extracting(Pick::inventoryBalanceId).containsExactly(3L, 2L, 1L);
    }

    @Test
    void 위치_코드가_앞서도_먼저_입고된_LOT를_먼저_쓴다() {
        Result result = allocate(10, 1,
                candidate(1, 2, 30, 10, "A-01"),
                candidate(2, 1, 30, 10, "Z-99"));

        assertThat(result.picks()).extracting(Pick::inventoryBalanceId).containsExactly(2L);
    }

    // ---------- 재고 부족 ----------

    @Test
    void 가용_재고보다_큰_요청은_가용_수량까지만_할당하고_나머지는_부족분이다() {
        Result result = allocate(100, 1,
                candidate(1, 1, 30, 50),
                candidate(2, 2, 60, 20));

        assertThat(result.picks()).extracting(Pick::quantity).containsExactly(50, 20);
        assertThat(result.shortage()).isEqualTo(30);
    }

    @Test
    void 후보가_없으면_전부_부족분이다() {
        Result result = allocate(10, 1);

        assertThat(result.picks()).isEmpty();
        assertThat(result.shortage()).isEqualTo(10);
    }

    @Test
    void 배정_수량과_부족분의_합은_요청_수량과_같고_후보_가용_수량을_넘지_않는다() {
        Result result = allocate(45, 1,
                candidate(1, 1, 30, 20),
                candidate(2, 2, 60, 20));

        int picked = result.picks().stream().mapToInt(Pick::quantity).sum();
        assertThat(picked + result.shortage()).isEqualTo(45);
        assertThat(result.picks()).allSatisfy(pick -> assertThat(pick.quantity()).isLessThanOrEqualTo(20));
    }

    @Test
    void 가용_수량이_0인_후보는_제외한다() {
        Result result = allocate(10, 1,
                candidate(1, 1, 30, 0),
                candidate(2, 2, 60, 10));

        assertThat(result.picks()).containsExactly(pick(2, 2, 60, 1, 10));
    }

    // ---------- 경계: 수량 ----------

    @Test
    void 수량_0_요청은_할당도_부족분도_없다() {
        Result result = allocate(0, 1, candidate(1, 1, 30, 50));

        assertThat(result.picks()).isEmpty();
        assertThat(result.shortage()).isZero();
    }

    @Test
    void 음수_요청은_VALIDATION_FAILED() {
        assertThatThrownBy(() -> allocate(-1, 1, candidate(1, 1, 30, 50)))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    // ---------- 경계: 만료·잔여 일수 ----------

    @Test
    void 만료된_LOT는_제외한다() {
        Result result = allocate(10, 1,
                candidate(1, 1, -1, 50),
                candidate(2, 2, 30, 10));

        assertThat(result.picks()).containsExactly(pick(2, 2, 30, 1, 10));
        assertThat(result.shortage()).isZero();
    }

    @Test
    void 만료_LOT만_있으면_전부_부족분이다() {
        Result result = allocate(10, 1, candidate(1, 1, -5, 50));

        assertThat(result.picks()).isEmpty();
        assertThat(result.shortage()).isEqualTo(10);
    }

    @Test
    void 잔여_일수가_기준과_같은_LOT는_포함하고_하루_모자란_LOT는_제외한다() {
        Result result = allocate(20, 3,
                candidate(1, 1, 2, 10),
                candidate(2, 2, 3, 10));

        assertThat(result.picks()).containsExactly(pick(2, 2, 3, 1, 10));
        assertThat(result.shortage()).isEqualTo(10);
    }

    @Test
    void 유통기한이_더_이른_LOT가_기준_미달이면_다음_적격_LOT에_할당한다() {
        Result result = allocate(10, 3,
                candidate(1, 1, 2, 10),
                candidate(2, 2, 5, 10));

        assertThat(result.picks()).containsExactly(pick(2, 2, 5, 1, 10));
    }

    @Test
    void 정책값이_0이면_유통기한_당일_LOT도_출고할_수_있고_전날_만료_LOT만_제외한다() {
        Result result = allocate(20, 0,
                candidate(1, 1, -1, 10),
                candidate(2, 2, 0, 10),
                candidate(3, 3, 1, 10));

        assertThat(result.picks()).containsExactly(pick(2, 2, 0, 1, 10), pick(3, 3, 1, 2, 10));
        assertThat(result.shortage()).isZero();
    }

    @Test
    void 정책값이_1이면_유통기한_당일_LOT는_출고할_수_없다() {
        Result result = allocate(10, 1,
                candidate(1, 1, 0, 10),
                candidate(2, 2, 1, 10));

        assertThat(result.picks()).containsExactly(pick(2, 2, 1, 1, 10));
    }

    @Test
    void 정책값이_음수여도_0으로_보정해_만료_LOT만_제외한다() {
        Result result = allocate(10, -5,
                candidate(1, 1, -1, 10),
                candidate(2, 2, 0, 10));

        assertThat(result.picks()).containsExactly(pick(2, 2, 0, 1, 10));
    }

    @Test
    void 기준일이_늦어지면_같은_LOT도_기준_미달이_된다() {
        Candidate lot = candidate(1, 1, 3, 10);

        Result onBase = allocator.allocate(10, List.of(lot), BASE, 3);
        Result nextDay = allocator.allocate(10, List.of(lot), BASE.plusDays(1), 3);

        assertThat(onBase.picks()).hasSize(1);
        assertThat(nextDay.picks()).isEmpty();
        assertThat(nextDay.shortage()).isEqualTo(10);
    }

    // ---------- 근거 표시 ----------

    @Test
    void 순번과_잔여_일수는_출고_가능_후보_기준으로_채운다() {
        // 만료 LOT(-1일)와 기준 미달 LOT(1일)는 순번에서 빠지고, 남은 후보가 1번부터 매겨진다.
        Result result = allocate(40, 3,
                candidate(1, 1, -1, 10),
                candidate(2, 2, 1, 10),
                candidate(3, 3, 5, 20),
                candidate(4, 4, 9, 20));

        assertThat(result.picks()).extracting(Pick::fefoRank).containsExactly(1, 2);
        assertThat(result.picks()).extracting(Pick::remainingDays).containsExactly(5L, 9L);
        assertThat(result.picks()).extracting(Pick::expirationDate)
                .containsExactly(BASE.plusDays(5), BASE.plusDays(9));
    }

    @Test
    void 잔여_일수_계산은_기준일부터_유통기한까지의_일수다() {
        assertThat(FefoAllocator.remainingDays(BASE, BASE.plusDays(7))).isEqualTo(7);
        assertThat(FefoAllocator.remainingDays(BASE, BASE)).isZero();
        assertThat(FefoAllocator.remainingDays(BASE, BASE.minusDays(2))).isEqualTo(-2);
    }

    // ---------- 출고 가능 판정과 출고 가능 수량 ----------

    @Test
    void 남은_일수가_최소_잔여_일수와_같으면_출고_가능하고_하루_모자라면_아니다() {
        assertThat(FefoAllocator.isEligible(candidate(1, 1, 3, 10), BASE, 3)).isTrue();
        assertThat(FefoAllocator.isEligible(candidate(1, 1, 2, 10), BASE, 3)).isFalse();
    }

    @Test
    void 최소_잔여_일수가_0이면_유통기한_당일은_가능하고_만료일_다음날은_아니다() {
        assertThat(FefoAllocator.isEligible(candidate(1, 1, 0, 10), BASE, 0)).isTrue();
        assertThat(FefoAllocator.isEligible(candidate(1, 1, -1, 10), BASE, 0)).isFalse();
    }

    @Test
    void 최소_잔여_일수가_음수면_0으로_본다() {
        assertThat(FefoAllocator.isEligible(candidate(1, 1, 0, 10), BASE, -5)).isTrue();
        assertThat(FefoAllocator.isEligible(candidate(1, 1, -1, 10), BASE, -5)).isFalse();
    }

    @Test
    void 가용_수량이_0이면_출고_가능하지_않다() {
        assertThat(FefoAllocator.isEligible(candidate(1, 1, 30, 0), BASE, 1)).isFalse();
    }

    @Test
    void 출고_가능_수량은_판정을_통과한_후보의_합이다() {
        int quantity = FefoAllocator.shippableQuantity(List.of(
                candidate(1, 1, 30, 50),
                candidate(2, 2, 1, 20),     // 기준 일수와 같아 포함
                candidate(3, 3, 0, 40),     // 하루 모자라 제외
                candidate(4, 4, -3, 10),    // 만료 제외
                candidate(5, 5, 60, 0)),    // 수량 없음
                BASE, 1);

        assertThat(quantity).isEqualTo(70);
        assertThat(FefoAllocator.shippableQuantity(List.of(), BASE, 1)).isZero();
    }

    @Test
    void 출고_가능_수량_조회와_실제_할당은_같은_후보를_쓴다() {
        List<Candidate> candidates = List.of(
                candidate(1, 1, 30, 50), candidate(2, 2, 1, 20), candidate(3, 3, 0, 40), candidate(4, 4, -3, 10));

        int shippable = FefoAllocator.shippableQuantity(candidates, BASE, 1);
        Result result = allocator.allocate(shippable + 5, candidates, BASE, 1);

        assertThat(result.picks().stream().mapToInt(Pick::quantity).sum()).isEqualTo(shippable);
        assertThat(result.shortage()).isEqualTo(5);
    }
}
