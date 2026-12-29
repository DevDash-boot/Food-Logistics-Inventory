package com.foodlogistics.outbound.allocation;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.common.audit.AuditLogRepository;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// 오래된 부분 할당을 풀고, 전부 할당할 수 있는 요청부터 다시 할당하는지 실제 재고로 확인한다.
@SpringBootTest
@Transactional
class PartialAllocationReleaseSchedulerTest {

    private static final LocalDate EXPIRATION = LocalDate.now().plusYears(1);

    @Autowired PartialAllocationReleaseScheduler scheduler;
    @Autowired AllocationService allocationService;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired EntityManager em;

    private Organization organization;
    private User user;
    private Customer customer;
    private InventoryBalance milk;
    private InventoryBalance rice;

    @BeforeEach
    void setUp() {
        String suffix = UUID.randomUUID().toString();
        organization = save(new Organization("자동 해제 " + suffix));
        user = save(new User(null, suffix, "unused-test-hash", "할당 담당", organization, UserStatus.ACTIVE));
        customer = save(Customer.create(organization, suffix.substring(0, 8), "출고처", null));
        Warehouse warehouse = save(Warehouse.builder().organization(organization).code("W").name("창고").build());
        StorageLocation location = save(StorageLocation.builder().warehouse(warehouse).code("A-01")
                .storageType(StorageType.CHILLED).capacity(1000).build());
        milk = stock("우유", location);
        rice = stock("쌀", location);
    }

    @Test
    void 재고를_나눠_잡고_함께_멈춘_두_요청을_풀고_하나를_전부_할당한다() {
        // 앞 요청은 우유만, 뒤 요청은 쌀만 잡아 둘 다 기다린다
        milk.increaseAvailable(10);
        Long first = allocate(order(10, 10));
        rice.increaseAvailable(10);
        Long second = allocate(order(10, 10));
        assertThat(status(first)).isEqualTo(OutboundStatus.WAITING_STOCK);
        assertThat(status(second)).isEqualTo(OutboundStatus.WAITING_STOCK);
        allocatedAgo(first, Duration.ofHours(49));
        allocatedAgo(second, Duration.ofHours(49));

        scheduler.releaseExpired();

        assertThat(status(first)).isEqualTo(OutboundStatus.ALLOCATED);
        assertThat(held(first)).isEqualTo(20);
        assertThat(status(second)).isEqualTo(OutboundStatus.REQUESTED);
        assertThat(held(second)).isZero();
        assertStock(milk, 0, 10);
        assertStock(rice, 0, 10);
        // 이력에는 원래 할당한 사용자와 자동 해제 표시가 남는다
        assertThat(auditLogRepository.findByTargets(organization.getId(), "OutboundOrder", second, "OutboundOrder", second))
                .filteredOn(log -> log.getAction().equals("OUTBOUND_ALLOCATION_AUTO_RELEASED"))
                .singleElement()
                .satisfies(log -> {
                    assertThat(log.getChangeSummary()).startsWith("오래된 부분 할당 자동 해제 수량 10");
                    assertThat(log.getUser().getId()).isEqualTo(user.getId());
                });
    }

    @Test
    void 여전히_부족하면_재고만_돌려주고_다시_잡지_않는다() {
        milk.increaseAvailable(4);
        Long id = allocate(order(10, 0));
        allocatedAgo(id, Duration.ofHours(49));

        scheduler.releaseExpired();

        assertThat(status(id)).isEqualTo(OutboundStatus.REQUESTED);
        assertThat(held(id)).isZero();
        assertStock(milk, 4, 0);
    }

    @Test
    void 이틀이_지나지_않았거나_전부_할당된_요청은_그대로_둔다() {
        milk.increaseAvailable(4);
        Long recent = allocate(order(10, 0));
        allocatedAgo(recent, Duration.ofHours(47));
        rice.increaseAvailable(5);
        Long full = allocate(order(0, 5));
        allocatedAgo(full, Duration.ofHours(100));

        scheduler.releaseExpired();

        assertThat(status(recent)).isEqualTo(OutboundStatus.WAITING_STOCK);
        assertThat(held(recent)).isEqualTo(4);
        assertThat(status(full)).isEqualTo(OutboundStatus.ALLOCATED);
        assertThat(held(full)).isEqualTo(5);
    }

    @Test
    void 조회한_뒤_다시_할당한_요청은_풀지_않는다() {
        milk.increaseAvailable(4);
        Long id = allocate(order(10, 0));

        assertThat(allocationService.releaseExpiredPartial(organization.getId(), id, LocalDateTime.now(ZoneId.of("Asia/Seoul")).minusHours(48)))
                .isEmpty();
        assertThat(held(id)).isEqualTo(4);
    }

    @Test
    void 한_요청이_실패해도_나머지를_처리한다() {
        AllocationRepository allocations = mock(AllocationRepository.class);
        OutboundOrderRepository orders = mock(OutboundOrderRepository.class);
        AllocationService service = mock(AllocationService.class);
        when(allocations.findExpiredPartials(any())).thenReturn(List.of(
                new AllocationRepository.ExpiredPartialRow(1L, 10L), new AllocationRepository.ExpiredPartialRow(1L, 11L)));
        when(service.releaseExpiredPartial(eq(1L), eq(10L), any())).thenThrow(new IllegalStateException("해제 실패"));
        when(service.releaseExpiredPartial(eq(1L), eq(11L), any())).thenReturn(Optional.of(7L));
        when(orders.findAllocatableIdsOrdered(eq(1L), any(), any())).thenReturn(List.of(11L));
        when(service.preview(1L, 11L)).thenReturn(
                new AllocationRes.PreviewDto(11L, OutboundStatus.REQUESTED, true, LocalDateTime.now(), List.of()));

        new PartialAllocationReleaseScheduler(allocations, orders, service, Clock.systemDefaultZone(), Duration.ofHours(48))
                .releaseExpired();

        verify(service).allocate(1L, 7L, 11L);
    }

    // ---------- 준비 ----------

    private InventoryBalance stock(String name, StorageLocation location) {
        Product product = save(Product.builder().organization(organization).sku(name).name(name)
                .storageType(StorageType.CHILLED).build());
        InventoryLot lot = save(new InventoryLot(product, "LOT-" + name, EXPIRATION.minusYears(1), EXPIRATION));
        return save(InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build());
    }

    private Long order(int milkQuantity, int riceQuantity) {
        OutboundOrder order = OutboundOrder.create(organization, customer, LocalDateTime.now().plusDays(7));
        if (milkQuantity > 0) {
            order.addLine(milk.getInventoryLot().getProduct(), milkQuantity);
        }
        if (riceQuantity > 0) {
            order.addLine(rice.getInventoryLot().getProduct(), riceQuantity);
        }
        return save(order).getId();
    }

    private Long allocate(Long orderId) {
        em.flush();
        allocationService.allocate(organization.getId(), user.getId(), orderId);
        return orderId;
    }

    // 할당 시각은 저장할 때 자동으로 채워지므로 과거로 옮긴다
    private void allocatedAgo(Long orderId, Duration ago) {
        em.flush();
        em.createNativeQuery("update allocation_tb set created_at = :at where outbound_order_id = :id")
                .setParameter("at", LocalDateTime.now(ZoneId.of("Asia/Seoul")).minus(ago)).setParameter("id", orderId).executeUpdate();
        em.clear();
        milk = em.find(InventoryBalance.class, milk.getId());
        rice = em.find(InventoryBalance.class, rice.getId());
        organization = em.find(Organization.class, organization.getId());
        customer = em.find(Customer.class, customer.getId());
    }

    private OutboundStatus status(Long orderId) {
        return em.find(OutboundOrder.class, orderId).getStatus();
    }

    private int held(Long orderId) {
        return allocationService.getAllocations(organization.getId(), orderId).stream()
                .filter(allocation -> allocation.status() == AllocationStatus.ALLOCATED)
                .mapToInt(AllocationRes.AllocationDto::quantity).sum();
    }

    private void assertStock(InventoryBalance balance, int available, int allocated) {
        InventoryBalance found = em.find(InventoryBalance.class, balance.getId());
        assertThat(found.getAvailableQuantity()).isEqualTo(available);
        assertThat(found.getAllocatedQuantity()).isEqualTo(allocated);
    }

    private <T> T save(T entity) {
        em.persist(entity);
        return entity;
    }
}
