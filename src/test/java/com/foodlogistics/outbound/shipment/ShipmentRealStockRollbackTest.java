package com.foodlogistics.outbound.shipment;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransaction;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionType;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.outbound.allocation.AllocationRepository;
import com.foodlogistics.outbound.allocation.AllocationService;
import com.foodlogistics.outbound.allocation.AllocationStatus;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import com.foodlogistics.outbound.picking.PickingRepository;
import com.foodlogistics.outbound.picking.PickingReq;
import com.foodlogistics.outbound.picking.PickingRes;
import com.foodlogistics.outbound.picking.PickingService;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionReq;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionResult;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// 실제 재고로 출고 확정 중 차감 오류가 나면 재고·이력·상태가 모두 원복되는지 확인한다. (#10)
// 매번 새 조직을 만들어 쓰므로 데이터를 지우지 않는다.
@SpringBootTest
class ShipmentRealStockRollbackTest {

    private static final LocalDateTime REQUESTED_AT = LocalDateTime.of(2030, 1, 10, 9, 0);
    private static final LocalDate EXPIRATION = LocalDate.of(2030, 3, 1);

    @Autowired ShipmentService shipmentService;
    @Autowired com.foodlogistics.outbound.lotTrace.LotTraceService lotTraceService;
    @Autowired AllocationService allocationService;
    @Autowired AllocationRepository allocationRepository;
    @Autowired PickingService pickingService;
    @Autowired PickingRepository pickingRepository;
    @Autowired ShippingInspectionService inspectionService;
    @Autowired OutboundOrderRepository outboundOrderRepository;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;

    private long orgId;
    private long userId;
    private long orderId;
    private long firstBalanceId;
    private long secondBalanceId;

    @BeforeEach
    void setUp() {
        // 상품 2개, 상품마다 재고 10개, 요청은 상품마다 7개
        tx.executeWithoutResult(status -> {
            String suffix = UUID.randomUUID().toString();
            Organization org = save(new Organization("Rollback " + suffix));
            User user = save(new User(null, suffix + "-u", "unused-test-hash", "Tester", org, UserStatus.ACTIVE));
            Customer customer = save(Customer.create(org, "C-" + suffix.substring(0, 8), "출고처", null));
            Warehouse warehouse = save(Warehouse.builder().organization(org).code("W").name("Test").build());
            StorageLocation location = save(StorageLocation.builder().warehouse(warehouse).code("LOC")
                    .storageType(StorageType.CHILLED).capacity(100000).build());
            OutboundOrder order = OutboundOrder.create(org, customer, REQUESTED_AT);
            long[] balanceIds = new long[2];
            for (int i = 0; i < 2; i++) {
                Product product = save(Product.builder().organization(org).sku("P" + i).name("P" + i)
                        .storageType(StorageType.CHILLED).build());
                InventoryLot lot = save(new InventoryLot(product, "L" + i, EXPIRATION.minusMonths(2), EXPIRATION));
                InventoryBalance balance = InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build();
                balance.increaseAvailable(10);
                location.increaseUsedCapacity(10);
                balanceIds[i] = save(balance).getId();
                order.addLine(product, 7);
            }
            orgId = org.getId();
            userId = user.getId();
            orderId = save(order).getId();
            firstBalanceId = Math.min(balanceIds[0], balanceIds[1]);
            secondBalanceId = Math.max(balanceIds[0], balanceIds[1]);
        });

        allocationService.allocate(orgId, userId, orderId);
        Long taskId = pickingRepository.findByOutboundOrderId(orderId).orElseThrow().getId();
        List<PickingReq.LineDto> lines = pickingService.start(orgId, userId, taskId).lines().stream()
                .map((PickingRes.PickingLineDto line) -> new PickingReq.LineDto(line.id(), line.allocatedQuantity(), null))
                .toList();
        pickingService.complete(orgId, userId, taskId, new PickingReq.CompleteDto(lines));
        inspectionService.inspect(orgId, userId, orderId,
                new ShippingInspectionReq.CreateDto(ShippingInspectionResult.PASSED, null, null));
    }

    private <T> T save(T entity) {
        em.persist(entity);
        return entity;
    }

    private InventoryBalance balance(long id) {
        return tx.execute(status -> em.find(InventoryBalance.class, id));
    }

    private List<InventoryTransaction> history(long balanceId) {
        return tx.execute(status -> em.createQuery(
                        "select t from InventoryTransaction t where t.inventoryBalance.id = :id order by t.id",
                        InventoryTransaction.class)
                .setParameter("id", balanceId).getResultList());
    }

    @Test
    void 뒤쪽_재고의_차감이_실패하면_앞쪽_재고와_이력도_원복된다() {
        // 뒤쪽 재고의 할당 수량을 미리 비워 두 번째 차감이 실패하게 한다.
        tx.executeWithoutResult(status -> em.find(InventoryBalance.class, secondBalanceId).releaseAllocation(7));

        assertThatThrownBy(() -> shipmentService.confirm(orgId, userId, orderId))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorCode()).isNotEqualTo(ErrorCode.NOT_FOUND));

        // 보관 위치 사용량도 원복
        assertThat(tx.<Integer>execute(status -> em.find(InventoryBalance.class, firstBalanceId)
                .getStorageLocation().getUsedCapacity())).isEqualTo(20);
        // 앞쪽 재고는 할당 상태 그대로이고 출고 이력이 없다.
        InventoryBalance first = balance(firstBalanceId);
        assertThat(first.getAllocatedQuantity()).isEqualTo(7);
        assertThat(first.getAvailableQuantity()).isEqualTo(3);
        assertThat(history(firstBalanceId)).extracting(InventoryTransaction::getType)
                .containsExactly(InventoryTransactionType.ALLOCATION);
        assertThat(history(secondBalanceId)).extracting(InventoryTransaction::getType)
                .doesNotContain(InventoryTransactionType.SHIPMENT);
        // 요청과 할당 상태도 그대로다.
        OutboundOrder order = outboundOrderRepository.findById(orderId).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OutboundStatus.INSPECTING);
        assertThat(order.getShippedAt()).isNull();
        assertThat(allocationRepository.findByOutboundOrderIdAndAllocationStatus(orderId, AllocationStatus.PICKED))
                .hasSize(2);
    }

    @Test
    void 확정하면_실제_재고의_LOT로_출고처와_수량을_추적할_수_있다() {
        shipmentService.confirm(orgId, userId, orderId);

        Long lotId = tx.execute(status -> em.find(InventoryBalance.class, firstBalanceId).getInventoryLot().getId());
        var trace = lotTraceService.trace(orgId, lotId);

        assertThat(trace.shipments()).hasSize(1);
        assertThat(trace.shipments().getFirst().outboundOrderId()).isEqualTo(orderId);
        assertThat(trace.shipments().getFirst().quantity()).isEqualTo(7);
        assertThat(trace.shipments().getFirst().customerName()).isEqualTo("출고처");
        assertThat(trace.shipments().getFirst().shippedAt()).isNotNull();
        // 확정되지 않은 다른 조직은 추적할 수 없다
        assertThatThrownBy(() -> lotTraceService.trace(Long.MAX_VALUE, lotId))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void 할당_뒤_만료된_LOT가_있으면_확정을_막고_재고와_이력을_바꾸지_않는다() {
        // 앞쪽 재고의 LOT만 만료 처리
        tx.executeWithoutResult(status -> {
            Long lotId = em.find(InventoryBalance.class, firstBalanceId).getInventoryLot().getId();
            em.createQuery("update InventoryLot l set l.expirationDate = :date where l.id = :id")
                    .setParameter("date", LocalDate.now().minusDays(1))
                    .setParameter("id", lotId)
                    .executeUpdate();
        });

        assertThatThrownBy(() -> shipmentService.confirm(orgId, userId, orderId))
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE))
                .hasMessageContaining("출고 기준에 미달한 LOT");

        for (long balanceId : new long[]{firstBalanceId, secondBalanceId}) {
            assertThat(balance(balanceId).getAllocatedQuantity()).isEqualTo(7);
            assertThat(balance(balanceId).getAvailableQuantity()).isEqualTo(3);
            assertThat(history(balanceId)).extracting(InventoryTransaction::getType)
                    .containsExactly(InventoryTransactionType.ALLOCATION);
        }
        OutboundOrder order = outboundOrderRepository.findById(orderId).orElseThrow();
        assertThat(order.getStatus()).isEqualTo(OutboundStatus.INSPECTING);
        assertThat(order.getShippedAt()).isNull();
    }
}
