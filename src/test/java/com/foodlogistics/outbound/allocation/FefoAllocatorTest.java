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
        return new Candidate(balanceId, lotId, BASE.plusDays(daysFromBase), qty);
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

        assertThat(result.picks()).containsExactly(new Pick(1L, 1L, 50), new Pick(2L, 2L, 20));
        assertThat(result.shortage()).isZero();
    }

    @Test
    void 첫_LOT_안에서_끝나면_뒤_LOT은_쓰지_않는다() {
        Result result = allocate(30, 1,
                candidate(1, 1, 30, 50),
                candidate(2, 2, 60, 20));

        assertThat(result.picks()).containsExactly(new Pick(1L, 1L, 30));
        assertThat(result.shortage()).isZero();
    }

    @Test
    void 입력_순서와_상관없이_유통기한_오름차순으로_할당한다() {
        Result result = allocate(60, 1,
                candidate(2, 2, 60, 20),
                candidate(1, 1, 30, 50));

        assertThat(result.picks()).containsExactly(new Pick(1L, 1L, 50), new Pick(2L, 2L, 10));
    }

    @Test
    void 유통기한이_같으면_LOT_id_다음_위치_재고_id_순으로_할당한다() {
        Result result = allocate(30, 1,
                candidate(5, 2, 30, 10),
                candidate(4, 1, 30, 10),
                candidate(3, 1, 30, 10));

        assertThat(result.picks()).extracting(Pick::inventoryBalanceId).containsExactly(3L, 4L, 5L);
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

        assertThat(result.picks()).containsExactly(new Pick(2L, 2L, 10));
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

        assertThat(result.picks()).containsExactly(new Pick(2L, 2L, 10));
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

        assertThat(result.picks()).containsExactly(new Pick(2L, 2L, 10));
        assertThat(result.shortage()).isEqualTo(10);
    }

    @Test
    void 유통기한이_더_이른_LOT가_기준_미달이면_다음_적격_LOT에_할당한다() {
        Result result = allocate(10, 3,
                candidate(1, 1, 2, 10),
                candidate(2, 2, 5, 10));

        assertThat(result.picks()).containsExactly(new Pick(2L, 2L, 10));
    }

    @Test
    void 정책값이_0이면_유통기한_당일_LOT도_출고할_수_있고_전날_만료_LOT만_제외한다() {
        Result result = allocate(20, 0,
                candidate(1, 1, -1, 10),
                candidate(2, 2, 0, 10),
                candidate(3, 3, 1, 10));

        assertThat(result.picks()).containsExactly(new Pick(2L, 2L, 10), new Pick(3L, 3L, 10));
        assertThat(result.shortage()).isZero();
    }

    @Test
    void 정책값이_1이면_유통기한_당일_LOT는_출고할_수_없다() {
        Result result = allocate(10, 1,
                candidate(1, 1, 0, 10),
                candidate(2, 2, 1, 10));

        assertThat(result.picks()).containsExactly(new Pick(2L, 2L, 10));
    }

    @Test
    void 정책값이_음수여도_0으로_보정해_만료_LOT만_제외한다() {
        Result result = allocate(10, -5,
                candidate(1, 1, -1, 10),
                candidate(2, 2, 0, 10));

        assertThat(result.picks()).containsExactly(new Pick(2L, 2L, 10));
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
}
