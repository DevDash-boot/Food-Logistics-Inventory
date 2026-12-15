package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.supplier.Supplier;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class InboundConfirmationTest {
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;
    @Autowired InboundRepository orders;
    @Autowired InboundOrderService service;

    private Long orgId;
    private Long orderId;
    private Long supplierId;

    @BeforeEach
    void setup() {
        tx.executeWithoutResult(t -> {
            Organization org = new Organization("입고 동시성 테스트");
            em.persist(org);
            Supplier supplier = Supplier.builder().organization(org).name("거래처").code("LOCK").build();
            em.persist(supplier);
            InboundOrder order = InboundOrder.builder().organization(org).supplier(supplier)
                    .expectedDate(LocalDate.now()).build();
            order.startInspection();
            order.setPassed();
            em.persist(order);
            orgId = org.getId();
            supplierId = supplier.getId();
            orderId = order.getId();
        });
    }

    @AfterEach
    void cleanup() {
        tx.executeWithoutResult(t -> {
            em.remove(em.find(InboundOrder.class, orderId));
            em.remove(em.find(Supplier.class, supplierId));
            em.remove(em.find(Organization.class, orgId));
        });
    }

    @Test
    void 합격_검수기록이_없으면_확정_상태변경도_롤백한다() {
        var principal = new JwtPrincipal(1L, orgId, "tester", List.of());
        assertThatThrownBy(() -> service.confirm(principal, orderId))
                .isInstanceOf(ApiException.class).extracting("errorCode").isEqualTo(ErrorCode.INVALID_STATE);
        assertThat(orders.findById(orderId).orElseThrow().getStatus()).isEqualTo(InboundStatus.PASSED);
    }

    @Test
    void 두_트랜잭션이_동시에_확정하면_하나만_적치대기로_전환한다() throws Exception {
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> confirmState(start));
            var second = pool.submit(() -> confirmState(start));
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        }
        assertThat(orders.findById(orderId).orElseThrow().getStatus()).isEqualTo(InboundStatus.PUTAWAY_PENDING);
    }

    // LOT 저장과 별개로 두 트랜잭션이 실제 주문 잠금과 상태 검사를 통과하는 횟수를 확인한다.
    private boolean confirmState(CyclicBarrier start) throws Exception {
        start.await(5, TimeUnit.SECONDS);
        try {
            tx.executeWithoutResult(t -> orders.findWithLockByIdAndOrganizationId(orderId, orgId)
                    .orElseThrow().setConfirm());
            return true;
        } catch (ApiException e) {
            assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE);
            return false;
        }
    }
}
