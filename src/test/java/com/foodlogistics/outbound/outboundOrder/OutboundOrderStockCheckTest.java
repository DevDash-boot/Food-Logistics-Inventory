package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.outbound.customer.Customer;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

// 재고 확인 응답(StockCheckDto)의 부족 수량·전체 가능 여부 계산을 DB 없이 확인한다.
class OutboundOrderStockCheckTest {

    private static final Organization ORG = new Organization(1L, OrganizationStatus.ACTIVE, "테스트 조직");
    private static final Customer CUSTOMER = Customer.create(ORG, "C001", "테스트 출고처", null);
    private static final LocalDateTime REQUESTED_DATE = LocalDateTime.of(2026, 12, 10, 9, 0);

    @Test
    void 모든_상품의_가용_수량이_충분하면_allAvailable은_true이고_부족은_0이다() {
        OutboundOrder order = OutboundOrder.create(ORG, CUSTOMER, REQUESTED_DATE);
        order.addLine(10L, 5);
        order.addLine(20L, 3);

        OutboundOrderRes.StockCheckDto dto = new OutboundOrderRes.StockCheckDto(
                order, Map.of(10L, 5, 20L, 100));

        assertThat(dto.isAllAvailable()).isTrue();
        assertThat(dto.getLines()).allSatisfy(line -> assertThat(line.getShortage()).isZero());
    }

    @Test
    void 가용_수량이_부족한_상품의_shortage는_요청과의_차이다() {
        OutboundOrder order = OutboundOrder.create(ORG, CUSTOMER, REQUESTED_DATE);
        order.addLine(10L, 20);

        OutboundOrderRes.StockCheckDto dto = new OutboundOrderRes.StockCheckDto(
                order, Map.of(10L, 15));

        assertThat(dto.isAllAvailable()).isFalse();
        OutboundOrderRes.StockCheckLineDto line = dto.getLines().get(0);
        assertThat(line.getRequestedQuantity()).isEqualTo(20);
        assertThat(line.getAvailableQuantity()).isEqualTo(15);
        assertThat(line.getShortage()).isEqualTo(5);
    }

    @Test
    void 가용_맵에_없는_상품은_가용_0으로_보고_요청_전체가_부족이다() {
        OutboundOrder order = OutboundOrder.create(ORG, CUSTOMER, REQUESTED_DATE);
        order.addLine(10L, 4);

        OutboundOrderRes.StockCheckDto dto = new OutboundOrderRes.StockCheckDto(order, Map.of());

        OutboundOrderRes.StockCheckLineDto line = dto.getLines().get(0);
        assertThat(line.getAvailableQuantity()).isZero();
        assertThat(line.getShortage()).isEqualTo(4);
        assertThat(dto.isAllAvailable()).isFalse();
    }

    @Test
    void 가용_수량이_요청보다_많아도_shortage는_음수가_되지_않는다() {
        OutboundOrder order = OutboundOrder.create(ORG, CUSTOMER, REQUESTED_DATE);
        order.addLine(10L, 2);

        OutboundOrderRes.StockCheckDto dto = new OutboundOrderRes.StockCheckDto(
                order, Map.of(10L, 50));

        assertThat(dto.getLines().get(0).getShortage()).isZero();
    }

    @Test
    void 재고_확인은_요청의_상태를_바꾸지_않는다() {
        OutboundOrder order = OutboundOrder.create(ORG, CUSTOMER, REQUESTED_DATE);
        order.addLine(10L, 20);

        new OutboundOrderRes.StockCheckDto(order, Map.of(10L, 1));

        assertThat(order.getStatus()).isEqualTo(OutboundStatus.REQUESTED);
    }
}
