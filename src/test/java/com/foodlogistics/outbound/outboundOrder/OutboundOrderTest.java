package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.outbound.customer.Customer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 출고 요청 엔터티의 생성·라인 추가·상태 전이 규칙을 DB 없이 확인한다.
class OutboundOrderTest {

    private static final Organization ORG = new Organization(1L, OrganizationStatus.ACTIVE, "테스트 조직");
    private static final Customer CUSTOMER = Customer.create(ORG, "C001", "테스트 출고처", null);
    private static final LocalDateTime REQUESTED_DATE = LocalDateTime.of(2026, 12, 10, 9, 0);

    private OutboundOrder newOrder() {
        return OutboundOrder.create(ORG, CUSTOMER, REQUESTED_DATE);
    }

    // 저장 전 라인은 id가 없으므로, 수량 수정 테스트에서는 저장된 것처럼 id를 넣어 둔다.
    private OutboundLine lineWithId(OutboundOrder order, int index, Long id) {
        OutboundLine line = order.getLines().get(index);
        ReflectionTestUtils.setField(line, "id", id);
        return line;
    }

    private void assertApiError(Runnable action, ErrorCode expected) {
        assertThatThrownBy(action::run)
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(expected);
    }

    // ---------- 생성 ----------

    @Test
    void 생성_직후에는_REQUESTED_상태이고_라인이_없다() {
        OutboundOrder order = newOrder();

        assertThat(order.getStatus()).isEqualTo(OutboundStatus.REQUESTED);
        assertThat(order.getOrganization()).isSameAs(ORG);
        assertThat(order.getCustomer()).isSameAs(CUSTOMER);
        assertThat(order.getRequestedDate()).isEqualTo(REQUESTED_DATE);
        assertThat(order.getLines()).isEmpty();
    }

    @Test
    void 조직이나_출고처나_요청일이_없으면_생성할_수_없다() {
        assertApiError(() -> OutboundOrder.create(null, CUSTOMER, REQUESTED_DATE), ErrorCode.VALIDATION_FAILED);
        assertApiError(() -> OutboundOrder.create(ORG, null, REQUESTED_DATE), ErrorCode.VALIDATION_FAILED);
        assertApiError(() -> OutboundOrder.create(ORG, CUSTOMER, null), ErrorCode.VALIDATION_FAILED);
    }

    // ---------- 라인 추가 ----------

    @Test
    void 라인을_추가하면_양방향_연관관계가_함께_맞춰진다() {
        OutboundOrder order = newOrder();

        order.addLine(product(10L), 5);

        assertThat(order.getLines()).hasSize(1);
        OutboundLine line = order.getLines().get(0);
        assertThat(line.getOutboundOrder()).isSameAs(order);
        assertThat(line.getProductId()).isEqualTo(10L);
        assertThat(line.getRequestedQuantity()).isEqualTo(5);
    }

    @Test
    void 같은_상품을_두_번_추가하면_VALIDATION_FAILED이고_라인은_하나만_남는다() {
        OutboundOrder order = newOrder();
        order.addLine(product(10L), 5);

        assertApiError(() -> order.addLine(product(10L), 3), ErrorCode.VALIDATION_FAILED);
        assertThat(order.getLines()).hasSize(1);
        assertThat(order.getLines().get(0).getRequestedQuantity()).isEqualTo(5);
    }

    @Test
    void 다른_상품은_각각_한_라인씩_추가할_수_있다() {
        OutboundOrder order = newOrder();

        order.addLine(product(10L), 5);
        order.addLine(product(20L), 3);

        assertThat(order.getLines()).hasSize(2);
    }

    @Test
    void 요청_수량이_1이면_라인을_추가할_수_있다() {
        OutboundOrder order = newOrder();

        order.addLine(product(10L), 1);

        assertThat(order.getLines()).hasSize(1);
    }

    @Test
    void 요청_수량이_0_이하이면_VALIDATION_FAILED() {
        OutboundOrder order = newOrder();

        assertApiError(() -> order.addLine(product(10L), 0), ErrorCode.VALIDATION_FAILED);
        assertApiError(() -> order.addLine(product(10L), -1), ErrorCode.VALIDATION_FAILED);
        assertThat(order.getLines()).isEmpty();
    }

    @Test
    void 상품이_없으면_VALIDATION_FAILED() {
        OutboundOrder order = newOrder();

        assertApiError(() -> order.addLine(null, 5), ErrorCode.VALIDATION_FAILED);
    }

    // ---------- 가용 재고 판단 반영 ----------

    @Test
    void 재고가_부족하면_WAITING_STOCK이_된다() {
        OutboundOrder order = newOrder();

        order.applyStockCheck(false);

        assertThat(order.getStatus()).isEqualTo(OutboundStatus.WAITING_STOCK);
    }

    @Test
    void 대기_상태에서_재고가_충분해지면_REQUESTED로_돌아간다() {
        OutboundOrder order = newOrder();
        order.applyStockCheck(false);

        order.applyStockCheck(true);

        assertThat(order.getStatus()).isEqualTo(OutboundStatus.REQUESTED);
    }

    @Test
    void 이미_대기_상태여도_다시_부족으로_반영할_수_있다() {
        OutboundOrder order = newOrder();
        order.applyStockCheck(false);

        order.applyStockCheck(false);

        assertThat(order.getStatus()).isEqualTo(OutboundStatus.WAITING_STOCK);
    }

    // ---------- 취소 ----------

    @Test
    void 요청_상태와_대기_상태는_취소할_수_있다() {
        OutboundOrder requested = newOrder();
        OutboundOrder waiting = newOrder();
        waiting.applyStockCheck(false);

        requested.cancel();
        waiting.cancel();

        assertThat(requested.getStatus()).isEqualTo(OutboundStatus.CANCELLED);
        assertThat(waiting.getStatus()).isEqualTo(OutboundStatus.CANCELLED);
    }

    @Test
    void 취소된_요청은_다시_취소하거나_수정할_수_없다() {
        OutboundOrder order = newOrder();
        order.addLine(product(10L), 5);
        lineWithId(order, 0, 1L);
        order.cancel();

        assertApiError(order::cancel, ErrorCode.INVALID_STATE);
        assertApiError(() -> order.addLine(product(20L), 3), ErrorCode.INVALID_STATE);
        assertApiError(() -> order.changeLineQuantity(1L, 7), ErrorCode.INVALID_STATE);
        assertApiError(() -> order.applyStockCheck(true), ErrorCode.INVALID_STATE);
    }

    @Test
    void 할당_이후에는_수량_수정과_취소를_막는다() {
        OutboundOrder order = newOrder();
        order.addLine(product(10L), 5);
        lineWithId(order, 0, 1L);
        // ALLOCATED로 가는 메서드는 #6에서 생기므로, 지금은 상태만 직접 넣어 규칙을 확인한다.
        ReflectionTestUtils.setField(order, "status", OutboundStatus.ALLOCATED);

        assertApiError(() -> order.changeLineQuantity(1L, 7), ErrorCode.INVALID_STATE);
        assertApiError(order::cancel, ErrorCode.INVALID_STATE);
        assertThat(order.getLines().get(0).getRequestedQuantity()).isEqualTo(5);
    }

    // ---------- 수량 수정 ----------

    @Test
    void 라인_수량을_수정할_수_있다() {
        OutboundOrder order = newOrder();
        order.addLine(product(10L), 5);
        OutboundLine line = lineWithId(order, 0, 1L);

        order.changeLineQuantity(1L, 8);

        assertThat(line.getRequestedQuantity()).isEqualTo(8);
    }

    @Test
    void 없는_라인을_수정하면_NOT_FOUND() {
        OutboundOrder order = newOrder();
        order.addLine(product(10L), 5);
        lineWithId(order, 0, 1L);

        assertApiError(() -> order.changeLineQuantity(99L, 8), ErrorCode.NOT_FOUND);
    }

    @Test
    void 수정_수량이_0_이하이면_VALIDATION_FAILED이고_기존_수량은_유지된다() {
        OutboundOrder order = newOrder();
        order.addLine(product(10L), 5);
        OutboundLine line = lineWithId(order, 0, 1L);

        assertApiError(() -> order.changeLineQuantity(1L, 0), ErrorCode.VALIDATION_FAILED);
        assertThat(line.getRequestedQuantity()).isEqualTo(5);
    }

    // ---------- 취소 사유 ----------

    @Test
    void 사유와_메모를_남기고_취소할_수_있다() {
        OutboundOrder order = newOrder();

        order.cancel(OutboundCancelReason.CUSTOMER_REQUEST, "  출고처가 취소 요청  ");

        assertThat(order.getStatus()).isEqualTo(OutboundStatus.CANCELLED);
        assertThat(order.getCancelReason()).isEqualTo(OutboundCancelReason.CUSTOMER_REQUEST);
        assertThat(order.getCancelMemo()).isEqualTo("출고처가 취소 요청");
    }

    @Test
    void 사유_없이도_취소할_수_있고_사유는_비어_있다() {
        OutboundOrder order = newOrder();

        order.cancel();

        assertThat(order.getStatus()).isEqualTo(OutboundStatus.CANCELLED);
        assertThat(order.getCancelReason()).isNull();
        assertThat(order.getCancelMemo()).isNull();
    }

    @Test
    void 기타_사유는_메모가_없으면_VALIDATION_FAILED이고_상태는_유지된다() {
        OutboundOrder order = newOrder();

        assertApiError(() -> order.cancel(OutboundCancelReason.OTHER, null), ErrorCode.VALIDATION_FAILED);
        assertApiError(() -> order.cancel(OutboundCancelReason.OTHER, "  "), ErrorCode.VALIDATION_FAILED);
        assertThat(order.getStatus()).isEqualTo(OutboundStatus.REQUESTED);

        order.cancel(OutboundCancelReason.OTHER, "직접 입력");
        assertThat(order.getCancelMemo()).isEqualTo("직접 입력");
    }

    @Test
    void 이미_취소된_요청은_사유로도_다시_취소할_수_없다() {
        OutboundOrder order = newOrder();
        order.cancel(OutboundCancelReason.WRONG_ENTRY, null);

        assertApiError(() -> order.cancel(OutboundCancelReason.OUT_OF_STOCK, null), ErrorCode.INVALID_STATE);
        assertThat(order.getCancelReason()).isEqualTo(OutboundCancelReason.WRONG_ENTRY);
    }

    // ---------- 요청일·출고처 변경 ----------

    @Test
    void 요청일과_출고처를_함께_바꿀_수_있다() {
        OutboundOrder order = newOrder();
        Customer other = Customer.create(ORG, "C002", "다른 출고처", null);
        LocalDateTime newDate = REQUESTED_DATE.plusDays(3);

        order.changeRequestInfo(newDate, other);

        assertThat(order.getRequestedDate()).isEqualTo(newDate);
        assertThat(order.getCustomer()).isSameAs(other);
    }

    @Test
    void 보내지_않은_값은_그대로_둔다() {
        OutboundOrder order = newOrder();
        LocalDateTime newDate = REQUESTED_DATE.plusDays(1);
        Customer other = Customer.create(ORG, "C002", "다른 출고처", null);

        order.changeRequestInfo(newDate, null);
        assertThat(order.getRequestedDate()).isEqualTo(newDate);
        assertThat(order.getCustomer()).isSameAs(CUSTOMER);

        order.changeRequestInfo(null, other);
        assertThat(order.getRequestedDate()).isEqualTo(newDate);
        assertThat(order.getCustomer()).isSameAs(other);
    }

    @Test
    void 둘_다_보내지_않으면_VALIDATION_FAILED이고_값은_유지된다() {
        OutboundOrder order = newOrder();

        assertApiError(() -> order.changeRequestInfo(null, null), ErrorCode.VALIDATION_FAILED);
        assertThat(order.getRequestedDate()).isEqualTo(REQUESTED_DATE);
        assertThat(order.getCustomer()).isSameAs(CUSTOMER);
    }

    @ParameterizedTest
    @EnumSource(OutboundStatus.class)
    void 할당_전_두_상태에서만_요청일과_출고처를_바꿀_수_있다(OutboundStatus status) {
        OutboundOrder order = newOrder();
        ReflectionTestUtils.setField(order, "status", status);
        LocalDateTime newDate = REQUESTED_DATE.plusDays(1);

        if (status.isModifiable()) {
            order.changeRequestInfo(newDate, null);
            assertThat(order.getRequestedDate()).isEqualTo(newDate);
        } else {
            assertApiError(() -> order.changeRequestInfo(newDate, null), ErrorCode.INVALID_STATE);
            assertThat(order.getRequestedDate()).isEqualTo(REQUESTED_DATE);
        }
    }

    // ---------- 상태별 수정 가능 여부 ----------

    @ParameterizedTest
    @EnumSource(OutboundStatus.class)
    void 할당_전_두_상태만_수정할_수_있다(OutboundStatus status) {
        boolean expected = status == OutboundStatus.REQUESTED || status == OutboundStatus.WAITING_STOCK;

        assertThat(status.isModifiable()).isEqualTo(expected);
    }

    private static Product product(long id) {
        return Product.builder().id(id).build();
    }
}
