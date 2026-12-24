package com.foodlogistics.outbound.lotRecall;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLog;
import com.foodlogistics.common.audit.AuditLogRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLotRepository;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.picking.PickingLine;
import com.foodlogistics.outbound.shipment.ShipmentStockPort;
import com.foodlogistics.outbound.shipment.ShippabilityChecker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Pageable;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

// 같은 LOT의 리콜 등록·해제와 출고 확정 검사가 겹쳐도 순서대로 처리한다.
@SpringBootTest
class LotRecallConcurrencyTest {

    @Autowired LotRecallService lotRecallService;
    @Autowired LotRecallRepository lotRecallRepository;
    @Autowired OrganizationRepository organizationRepository;
    @Autowired UserRepository userRepository;
    @Autowired ProductRepository productRepository;
    @Autowired InventoryLotRepository inventoryLotRepository;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired Clock clock;
    @Autowired TransactionTemplate tx;

    private Long orgId;
    private Long userId;
    private Long lotId;
    private LotRecallReq.CreateDto request;

    @BeforeEach
    void setUp() {
        String suffix = UUID.randomUUID().toString();
        Organization organization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "리콜 동시성 " + suffix));
        orgId = organization.getId();
        userId = userRepository.save(User.builder().loginId(suffix).encodedPassword("test-hash")
                .name("리콜").organization(organization).build()).getId();
        Product product = productRepository.save(Product.builder().organization(organization)
                .sku("SKU-RC").name("상품").storageType(StorageType.CHILLED).build());
        lotId = inventoryLotRepository.save(new InventoryLot(product, "LOT-RC",
                LocalDate.now(), LocalDate.now().plusDays(30))).getId();
        request = new LotRecallReq.CreateDto(lotId, "세균 검출");
    }

    @Test
    void 첫_등록이_커밋되기_전의_두번째_등록은_기다렸다가_거절된다() throws Exception {
        CountDownLatch registered = new CountDownLatch(1);

        CompletableFuture<Void> first = CompletableFuture.runAsync(() -> tx.executeWithoutResult(status -> {
            lotRecallService.register(orgId, userId, request);
            registered.countDown();
            sleep();
        }));
        assertThat(registered.await(5, TimeUnit.SECONDS)).isTrue();
        Throwable failure = null;
        try {
            lotRecallService.register(orgId, userId, request);
        } catch (ApiException e) {
            failure = e;
        }
        first.get(5, TimeUnit.SECONDS);

        assertThat(failure).isNotNull();
        assertThat(lotRecallRepository.findActive(orgId)).hasSize(1);
    }

    @Test
    void 첫_해제가_커밋되기_전의_두번째_해제는_기다렸다가_거절되고_로그는_하나다() throws Exception {
        Long recallId = lotRecallService.register(orgId, userId, request).recall().id();
        CountDownLatch released = new CountDownLatch(1);

        CompletableFuture<Void> first = CompletableFuture.runAsync(() -> tx.executeWithoutResult(status -> {
            lotRecallService.release(orgId, userId, recallId);
            released.countDown();
            sleep();
        }));
        assertThat(released.await(5, TimeUnit.SECONDS)).isTrue();
        assertThatThrownBy(() -> lotRecallService.release(orgId, userId, recallId)).isInstanceOf(ApiException.class);
        first.get(5, TimeUnit.SECONDS);

        assertThat(auditLogRepository.searchByOrganization(orgId, Pageable.unpaged()))
                .extracting(AuditLog::getAction)
                .containsExactlyInAnyOrder("LOT_RECALL_REGISTERED", "LOT_RECALL_RELEASED");
    }

    @Test
    void 리콜_등록이_커밋되기_전의_출고_확정_검사는_기다렸다가_막는다() throws Exception {
        ShipmentStockPort stockPort = mock(ShipmentStockPort.class);
        given(stockPort.getLotForUpdate(any(), any()))
                .willReturn(new ShipmentStockPort.LotInfo(LocalDate.now().plusDays(30), 0));
        PickingLine line = mock(PickingLine.class, Answers.RETURNS_DEEP_STUBS);
        given(line.getQuantity()).willReturn(10);
        given(line.getAllocation().getInventoryBalanceId()).willReturn(1L);
        given(line.getAllocation().getInventoryLotId()).willReturn(lotId);
        OutboundOrder order = mock(OutboundOrder.class);
        given(order.getRequestedDate()).willReturn(LocalDate.now().atStartOfDay());
        ShippabilityChecker checker = new ShippabilityChecker(stockPort, clock, lotRecallRepository);
        CountDownLatch registered = new CountDownLatch(1);

        CompletableFuture<Void> recall = CompletableFuture.runAsync(() -> tx.executeWithoutResult(status -> {
            lotRecallService.register(orgId, userId, request);
            registered.countDown();
            sleep();
        }));
        assertThat(registered.await(5, TimeUnit.SECONDS)).isTrue();
        Boolean shippable = tx.execute(status -> checker.allShippable(orgId, order, List.of(line)));
        recall.get(5, TimeUnit.SECONDS);

        assertThat(shippable).isFalse();
    }

    private static void sleep() {
        try {
            Thread.sleep(300);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
