package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRes.OrderDto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 출고 요청 Service를 내장 H2로 확인한다. 테스트마다 롤백한다.
// 가용 재고는 #5 연동 전이라 Service의 임시 고정값(상품마다 100)을 기준으로 한다.
@SpringBootTest
@Transactional
class OutboundOrderServiceTest {

    private static final Long ORG_ID = 1L;
    private static final Long OTHER_ORG_ID = 2L;
    private static final int STUB_AVAILABLE = 100;
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");

    @Autowired
    OutboundOrderService outboundOrderService;

    // 오늘부터 N일 뒤 오전 9시 (요청일 규칙이 "오늘 이후"라서 고정 날짜를 쓰지 않는다)
    private static LocalDateTime futureAt(int days) {
        return LocalDate.now(BUSINESS_ZONE).plusDays(days).atTime(9, 0);
    }

    private OutboundOrderReq.CreateDto createReq(LocalDateTime date, OutboundOrderReq.LineDto... lines) {
        return new OutboundOrderReq.CreateDto(date, List.of(lines));
    }

    private OutboundOrderReq.LineDto line(Long productId, int quantity) {
        return new OutboundOrderReq.LineDto(productId, quantity);
    }

    private OrderDto create(Long orgId, int quantity) {
        return outboundOrderService.create(orgId, createReq(futureAt(7), line(10L, quantity)));
    }

    private void assertApiError(Runnable action, ErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(expected);
    }

    // ---------- 등록 ----------

    @Test
    void 재고가_충분하면_REQUESTED로_저장된다() {
        OrderDto res = create(ORG_ID, 20);

        assertThat(res.getId()).isNotNull();
        assertThat(res.getStatus()).isEqualTo(OutboundStatus.REQUESTED);
        assertThat(res.getLines()).hasSize(1);
        assertThat(res.getLines().get(0).getId()).isNotNull();
        assertThat(res.getLines().get(0).getRequestedQuantity()).isEqualTo(20);
    }

    @Test
    void 가용과_요청이_같으면_REQUESTED() {
        OrderDto res = create(ORG_ID, STUB_AVAILABLE);

        assertThat(res.getStatus()).isEqualTo(OutboundStatus.REQUESTED);
    }

    @Test
    void 한_상품이라도_재고가_부족하면_WAITING_STOCK() {
        OrderDto res = outboundOrderService.create(ORG_ID, createReq(futureAt(7),
                line(10L, 5),
                line(20L, STUB_AVAILABLE + 1)));

        assertThat(res.getStatus()).isEqualTo(OutboundStatus.WAITING_STOCK);
    }

    @Test
    void 같은_상품을_여러_줄로_요청하면_VALIDATION_FAILED이고_저장되지_않는다() {
        assertApiError(() -> outboundOrderService.create(ORG_ID, createReq(futureAt(7),
                line(10L, 60),
                line(10L, 40))), ErrorCode.VALIDATION_FAILED);

        PageResponse<OrderDto> all = outboundOrderService.search(ORG_ID,
                new OutboundOrderReq.SearchDto(null, null, null), PageRequest.of(0, 20));
        assertThat(all.content()).isEmpty();
    }

    @Test
    void 요청일이_어제이면_VALIDATION_FAILED() {
        LocalDateTime yesterday = LocalDate.now(BUSINESS_ZONE).minusDays(1).atTime(9, 0);

        assertApiError(() -> outboundOrderService.create(ORG_ID,
                createReq(yesterday, line(10L, 10))), ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void 가장_이른_출고일이면_등록된다() {
        // 실행 시각에 따라 가장 이른 출고일(오늘 또는 내일)이 달라지므로 규칙 함수로 계산한다
        LocalDateTime earliest = OutboundRequestDatePolicy
                .earliestRequestDate(LocalDateTime.now(BUSINESS_ZONE)).atStartOfDay();

        OrderDto res = outboundOrderService.create(ORG_ID, createReq(earliest, line(10L, 10)));

        assertThat(res.getId()).isNotNull();
        assertThat(res.getRequestedDate()).isEqualTo(earliest);
    }

    @Test
    void 가장_이른_출고일_하루_전이면_VALIDATION_FAILED() {
        LocalDateTime tooEarly = OutboundRequestDatePolicy
                .earliestRequestDate(LocalDateTime.now(BUSINESS_ZONE)).minusDays(1).atStartOfDay();

        assertApiError(() -> outboundOrderService.create(ORG_ID, createReq(tooEarly, line(10L, 10))),
                ErrorCode.VALIDATION_FAILED);
    }

    // ---------- 상세 ----------

    @Test
    void 상세는_라인마다_현재_가용_수량을_보여준다() {
        OrderDto created = create(ORG_ID, 20);

        OrderDto res = outboundOrderService.detail(ORG_ID, created.getId());

        assertThat(res.getId()).isEqualTo(created.getId());
        assertThat(res.getLines().get(0).getAvailableQuantity()).isEqualTo(STUB_AVAILABLE);
    }

    @Test
    void 다른_조직의_요청은_NOT_FOUND() {
        OrderDto created = create(ORG_ID, 20);

        assertApiError(() -> outboundOrderService.detail(OTHER_ORG_ID, created.getId()), ErrorCode.NOT_FOUND);
    }

    @Test
    void 없는_요청은_NOT_FOUND() {
        assertApiError(() -> outboundOrderService.detail(ORG_ID, 999_999L), ErrorCode.NOT_FOUND);
    }

    // ---------- 목록 ----------

    @Test
    void 목록은_같은_조직만_조회하고_상태와_기간으로_거른다() {
        OrderDto requested = outboundOrderService.create(ORG_ID,
                createReq(futureAt(7), line(10L, 10)));
        OrderDto waiting = outboundOrderService.create(ORG_ID,
                createReq(futureAt(14), line(10L, STUB_AVAILABLE + 1)));
        outboundOrderService.create(OTHER_ORG_ID,
                createReq(futureAt(7), line(10L, 10)));

        PageResponse<OrderDto> all = outboundOrderService.search(ORG_ID,
                new OutboundOrderReq.SearchDto(null, null, null), PageRequest.of(0, 20));
        PageResponse<OrderDto> onlyWaiting = outboundOrderService.search(ORG_ID,
                new OutboundOrderReq.SearchDto(OutboundStatus.WAITING_STOCK, null, null), PageRequest.of(0, 20));
        PageResponse<OrderDto> inRange = outboundOrderService.search(ORG_ID,
                new OutboundOrderReq.SearchDto(null, LocalDate.now(BUSINESS_ZONE).plusDays(5), LocalDate.now(BUSINESS_ZONE).plusDays(10)),
                PageRequest.of(0, 20));

        assertThat(all.content()).extracting(OrderDto::getId)
                .containsExactlyInAnyOrder(requested.getId(), waiting.getId());
        assertThat(onlyWaiting.content()).extracting(OrderDto::getId).containsExactly(waiting.getId());
        assertThat(inRange.content()).extracting(OrderDto::getId).containsExactly(requested.getId());
    }

    // ---------- 수량 수정 ----------

    @Test
    void 수량을_늘려_재고가_부족해지면_WAITING_STOCK() {
        OrderDto created = create(ORG_ID, 20);
        Long lineId = created.getLines().get(0).getId();

        OrderDto res = outboundOrderService.changeQuantity(ORG_ID, created.getId(), lineId,
                new OutboundOrderReq.ChangeQuantityDto(STUB_AVAILABLE + 1));

        assertThat(res.getStatus()).isEqualTo(OutboundStatus.WAITING_STOCK);
        assertThat(res.getLines().get(0).getRequestedQuantity()).isEqualTo(STUB_AVAILABLE + 1);
    }

    @Test
    void 수량을_줄여_재고가_충분해지면_REQUESTED로_돌아간다() {
        OrderDto created = create(ORG_ID, STUB_AVAILABLE + 1);
        Long lineId = created.getLines().get(0).getId();

        OrderDto res = outboundOrderService.changeQuantity(ORG_ID, created.getId(), lineId,
                new OutboundOrderReq.ChangeQuantityDto(30));

        assertThat(res.getStatus()).isEqualTo(OutboundStatus.REQUESTED);
    }

    @Test
    void 다른_조직의_요청은_수정할_수_없다() {
        OrderDto created = create(ORG_ID, 20);
        Long lineId = created.getLines().get(0).getId();

        assertApiError(() -> outboundOrderService.changeQuantity(OTHER_ORG_ID, created.getId(), lineId,
                new OutboundOrderReq.ChangeQuantityDto(30)), ErrorCode.NOT_FOUND);
    }

    // ---------- 취소 ----------

    @Test
    void 취소하면_CANCELLED가_되고_이후_수정과_재취소는_INVALID_STATE() {
        OrderDto created = create(ORG_ID, 20);
        Long lineId = created.getLines().get(0).getId();

        OrderDto res = outboundOrderService.cancel(ORG_ID, created.getId());

        assertThat(res.getStatus()).isEqualTo(OutboundStatus.CANCELLED);
        assertApiError(() -> outboundOrderService.cancel(ORG_ID, created.getId()), ErrorCode.INVALID_STATE);
        assertApiError(() -> outboundOrderService.changeQuantity(ORG_ID, created.getId(), lineId,
                new OutboundOrderReq.ChangeQuantityDto(30)), ErrorCode.INVALID_STATE);
    }
}
