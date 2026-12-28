package com.foodlogistics.outbound.shipment;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryChangeService;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryMovement.InventoryMovementService;
import com.foodlogistics.inventory.domain.inventoryMovement.InventoryMovementStatus;
import com.foodlogistics.inventory.domain.inventoryMovement.dto.InventoryMovementRequest;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.outbound.allocation.AllocationService;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import com.foodlogistics.outbound.picking.PickingLine;
import com.foodlogistics.outbound.picking.PickingReq;
import com.foodlogistics.outbound.picking.PickingService;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionReq;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionResult;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionService;
import jakarta.persistence.EntityManager;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

// 재고 이동·적치·반품 재입고가 출고 확정과 같은 재고·보관 위치를 두고 겹쳐도 교착 없이 둘 다 끝나는지 확인한다.
// 잠금 순서와 REPEATABLE READ는 MySQL에서만 확인할 수 있다. `./gradlew mysqlMigrationTest`로 돌린다.
@Tag("mysql")
@ActiveProfiles("prod")
@SpringBootTest(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
        + "com.foodlogistics.outbound.shipment.ShipmentMovementMysqlConcurrencyTest$BalanceLockGate")
class ShipmentMovementMysqlConcurrencyTest {

    private static final LocalDate EXPIRATION = LocalDate.of(2030, 3, 1);

    @Autowired AllocationService allocationService;
    @Autowired PickingService pickingService;
    @Autowired ShippingInspectionService shippingInspectionService;
    @Autowired ShipmentService shipmentService;
    @Autowired InventoryMovementService movementService;
    @Autowired InventoryChangeService inventoryChangeService;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;

    private record Fixture(long org, long user, long lot, long from, long to, long balance, long order, long movement) { }

    @ParameterizedTest(name = "재고 이동 선행 {0}")
    @ValueSource(booleans = {true, false})
    void 재고_이동과_출고_확정이_겹쳐도_둘_다_끝난다(boolean movementFirst) throws Exception {
        Fixture f = fixture();
        Callable<Object> move = () -> movementService.completeMovement(f.org(), f.user(), f.movement()).getStatus();
        Callable<Object> ship = () -> shipmentService.confirm(f.org(), f.user(), f.order()).status();

        List<Object> results = overlap(movementFirst ? move : ship, movementFirst ? ship : move);

        assertThat(results).containsExactlyInAnyOrder(InventoryMovementStatus.COMPLETED, OutboundStatus.SHIPPED);
        tx.executeWithoutResult(status -> {
            InventoryBalance source = em.find(InventoryBalance.class, f.balance());
            assertThat(source.getAvailableQuantity()).isEqualTo(70);
            assertThat(source.getAllocatedQuantity()).isZero();
            assertThat(em.find(StorageLocation.class, f.from()).getUsedCapacity()).isEqualTo(70);
            assertThat(em.find(StorageLocation.class, f.to()).getUsedCapacity()).isEqualTo(20);
            // 할당 1건, 출고 1건, 이동 출발·도착 2건
            assertThat(em.createQuery("select count(t) from InventoryTransaction t "
                            + "where t.inventoryBalance.inventoryLot.id = :lot", Long.class)
                    .setParameter("lot", f.lot()).getSingleResult()).isEqualTo(4);
        });
    }

    @ParameterizedTest(name = "{0}, 재고 증가 선행 {1}")
    @CsvSource({"적치,true", "적치,false", "재입고,true", "재입고,false"})
    void 적치나_재입고와_출고_확정이_겹쳐도_둘_다_끝난다(String kind, boolean increaseFirst) throws Exception {
        Fixture f = fixture();
        // 적치 라인·반품 번호는 거래 이력에 숫자로만 남아 임의의 값을 쓴다
        Callable<Object> increase = () -> {
            if (kind.equals("적치")) {
                inventoryChangeService.putaway(f.org(), f.lot(), f.from(), 5, 1L, f.user());
            } else {
                inventoryChangeService.returnRestock(f.org(), f.lot(), f.from(), 5, 999999L, f.user());
            }
            return kind;
        };
        Callable<Object> ship = () -> shipmentService.confirm(f.org(), f.user(), f.order()).status();

        List<Object> results = overlap(increaseFirst ? increase : ship, increaseFirst ? ship : increase);

        assertThat(results).containsExactlyInAnyOrder(kind, OutboundStatus.SHIPPED);
        tx.executeWithoutResult(status -> {
            // 100개에서 10개가 나가고 5개가 들어온다
            InventoryBalance balance = em.find(InventoryBalance.class, f.balance());
            assertThat(balance.getAvailableQuantity()).isEqualTo(95);
            assertThat(balance.getAllocatedQuantity()).isZero();
            assertThat(em.find(StorageLocation.class, f.from()).getUsedCapacity()).isEqualTo(95);
            // 할당 1건, 출고 1건, 재고 증가 1건
            assertThat(em.createQuery("select count(t) from InventoryTransaction t "
                            + "where t.inventoryBalance.inventoryLot.id = :lot", Long.class)
                    .setParameter("lot", f.lot()).getSingleResult()).isEqualTo(3);
        });
    }

    // 먼저 시작한 요청을 첫 재고 잠금 직전에 멈춘 뒤 다른 요청을 겹친다.
    private List<Object> overlap(Callable<Object> leader, Callable<Object> follower) throws Exception {
        CountDownLatch paused = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Future<Object> first = pool.submit(() -> {
                BalanceLockGate.arm(() -> {
                    paused.countDown();
                    await(resume);
                });
                try {
                    return leader.call();
                } finally {
                    BalanceLockGate.disarm();
                }
            });
            assertThat(paused.await(20, TimeUnit.SECONDS)).as("먼저 시작한 요청이 재고 잠금에 도달").isTrue();
            Future<Object> second = pool.submit(follower);
            // 뒤 요청이 끝나거나 잠금 대기에 들어갈 시간을 준다.
            try {
                second.get(3, TimeUnit.SECONDS);
            } catch (TimeoutException waiting) {
                // 앞 요청의 잠금을 기다리는 중
            } finally {
                resume.countDown();
            }
            return List.of(first.get(60, TimeUnit.SECONDS), second.get(60, TimeUnit.SECONDS));
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(30, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    // 재고 100개 중 10개는 검수까지 마친 출고 요청, 20개는 진행 중인 재고 이동
    private Fixture fixture() {
        Fixture base = tx.execute(status -> {
            String suffix = UUID.randomUUID().toString();
            Organization org = save(new Organization("Race " + suffix));
            User user = save(new User(null, suffix + "-u", "unused-test-hash", "Tester", org, UserStatus.ACTIVE));
            Customer customer = save(Customer.create(org, "C-" + suffix.substring(0, 8), "출고처", null));
            Warehouse warehouse = save(Warehouse.builder().organization(org).code("W").name("Test").build());
            StorageLocation from = save(location(warehouse, "FROM"));
            StorageLocation to = save(location(warehouse, "TO"));
            from.increaseUsedCapacity(100);
            Product product = save(Product.builder().organization(org).sku("P").name("P")
                    .storageType(StorageType.CHILLED).build());
            InventoryLot lot = save(new InventoryLot(product, "L", EXPIRATION.minusMonths(2), EXPIRATION));
            InventoryBalance balance = InventoryBalance.builder().inventoryLot(lot).storageLocation(from).build();
            balance.increaseAvailable(100);
            save(balance);
            OutboundOrder order = OutboundOrder.create(org, customer, LocalDateTime.of(2030, 1, 10, 9, 0));
            order.addLine(product, 10);
            save(order);
            return new Fixture(org.getId(), user.getId(), lot.getId(), from.getId(), to.getId(),
                    balance.getId(), order.getId(), 0);
        });

        allocationService.allocate(base.org(), base.user(), base.order());
        long task = tx.execute(status -> em.createQuery(
                        "select t.id from PickingTask t where t.outboundOrder.id = :id", Long.class)
                .setParameter("id", base.order()).getSingleResult());
        pickingService.start(base.org(), base.user(), task);
        List<PickingReq.LineDto> picked = tx.execute(status -> em.createQuery(
                        "select l from PickingLine l where l.pickingTask.id = :id", PickingLine.class)
                .setParameter("id", task).getResultList().stream()
                .map(line -> new PickingReq.LineDto(line.getId(), line.getAllocation().getQuantity(), null))
                .toList());
        pickingService.complete(base.org(), base.user(), task, new PickingReq.CompleteDto(picked));
        shippingInspectionService.inspect(base.org(), base.user(), base.order(),
                new ShippingInspectionReq.CreateDto(ShippingInspectionResult.PASSED, null, false));

        long movement = movementService.addMovement(base.org(), base.user(),
                new InventoryMovementRequest.AddMovement(base.lot(), base.from(), base.to(), 20, "동시성 확인")).getId();
        movementService.startMovement(base.org(), base.user(), movement);
        return new Fixture(base.org(), base.user(), base.lot(), base.from(), base.to(),
                base.balance(), base.order(), movement);
    }

    private StorageLocation location(Warehouse warehouse, String code) {
        return StorageLocation.builder().warehouse(warehouse).code(code)
                .storageType(StorageType.CHILLED).capacity(1000).build();
    }

    private <T> T save(T entity) {
        em.persist(entity);
        return entity;
    }

    public static class BalanceLockGate implements StatementInspector {
        private static final ThreadLocal<Runnable> HOOK = new ThreadLocal<>();

        static void arm(Runnable hook) {
            HOOK.set(hook);
        }

        static void disarm() {
            HOOK.remove();
        }

        @Override
        public String inspect(String sql) {
            Runnable hook = HOOK.get();
            String normalized = sql.toLowerCase(Locale.ROOT);
            if (hook != null && normalized.contains("inventory_balance_tb") && normalized.contains("for update")) {
                HOOK.remove();
                hook.run();
            }
            return sql;
        }
    }
}
