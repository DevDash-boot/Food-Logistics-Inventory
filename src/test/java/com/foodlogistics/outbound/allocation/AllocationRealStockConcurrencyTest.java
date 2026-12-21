package com.foodlogistics.outbound.allocation;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransaction;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

// 실제 재고 어댑터로 동시 요청을 보내 중복·초과 할당과 데드락이 없는지 확인한다.
// 매번 새 조직을 만들어 쓰므로 데이터를 지우지 않는다.
// 한계: H2의 행 잠금으로 확인한다. 실제 MySQL의 잠금 동작은 MySQL 대상 테스트로 따로 확인한다.
@SpringBootTest
class AllocationRealStockConcurrencyTest {

    private static final LocalDateTime REQUESTED_AT = LocalDateTime.of(2030, 1, 10, 9, 0);
    private static final LocalDate EXPIRATION = LocalDate.of(2030, 3, 1);
    private static final int ROUNDS = 5;

    @Autowired AllocationService allocationService;
    @Autowired AllocationRepository allocationRepository;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;

    private record Stock(long product, long balance) { }

    private record Fixture(long org, long user, long customer, List<Stock> stocks) { }

    // 상품마다 LOT 하나와 재고 하나를 만든다.
    private Fixture fixture(int productCount, int available) {
        return tx.execute(status -> {
            String suffix = UUID.randomUUID().toString();
            Organization org = save(new Organization("Concurrency " + suffix));
            User user = save(new User(null, suffix + "-u", "unused-test-hash", "Tester", org, UserStatus.ACTIVE));
            Customer customer = save(Customer.create(org, "C-" + suffix.substring(0, 8), "출고처", null));
            Warehouse warehouse = save(Warehouse.builder().organization(org).code("W").name("Test").build());
            StorageLocation location = save(StorageLocation.builder().warehouse(warehouse).code("LOC")
                    .storageType(StorageType.CHILLED).capacity(100000).build());
            List<Stock> stocks = new ArrayList<>();
            for (int i = 0; i < productCount; i++) {
                Product product = save(Product.builder().organization(org).sku("P" + i).name("P" + i)
                        .storageType(StorageType.CHILLED).build());
                InventoryLot lot = save(new InventoryLot(product, "L" + i, EXPIRATION.minusMonths(2), EXPIRATION));
                InventoryBalance balance = InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build();
                balance.increaseAvailable(available);
                stocks.add(new Stock(product.getId(), save(balance).getId()));
            }
            return new Fixture(org.getId(), user.getId(), customer.getId(), stocks);
        });
    }

    // 상품마다 같은 수량을 요청하는 출고 요청
    private long order(Fixture f, int quantityPerProduct) {
        return tx.execute(status -> {
            OutboundOrder order = OutboundOrder.create(
                    em.getReference(Organization.class, f.org()), em.getReference(Customer.class, f.customer()), REQUESTED_AT);
            for (Stock stock : f.stocks()) {
                order.addLine(em.getReference(Product.class, stock.product()), quantityPerProduct);
            }
            return save(order).getId();
        });
    }

    private <T> T save(T entity) {
        em.persist(entity);
        return entity;
    }

    // 모든 작업을 같은 시각에 시작시킨다.
    private <T> List<T> runTogether(List<Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        for (Callable<T> task : tasks) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return task.call();
            }));
        }
        ready.await();
        start.countDown();
        List<T> results = new ArrayList<>();
        for (Future<T> future : futures) {
            results.add(future.get(60, TimeUnit.SECONDS));
        }
        pool.shutdown();
        return results;
    }

    private int allocatedQuantity(long orderId, Fixture f) {
        return allocationRepository.findByOutboundOrderIdAndOutboundOrderOrganizationId(orderId, f.org())
                .stream().filter(a -> a.getAllocationStatus() == AllocationStatus.ALLOCATED)
                .mapToInt(Allocation::getQuantity).sum();
    }

    private InventoryBalance balance(long balanceId) {
        return tx.execute(status -> em.find(InventoryBalance.class, balanceId));
    }

    private List<InventoryTransaction> history(long balanceId) {
        return tx.execute(status -> em.createQuery(
                        "select t from InventoryTransaction t where t.inventoryBalance.id = :id order by t.id",
                        InventoryTransaction.class)
                .setParameter("id", balanceId).getResultList());
    }

    @Test
    void 같은_재고에_동시_출고_2건을_보내도_초과_할당이_없다() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            Fixture f = fixture(1, 10);
            long first = order(f, 7);
            long second = order(f, 7);

            List<AllocationRes.ResultDto> results = runTogether(List.of(
                    () -> allocationService.allocate(f.org(), f.user(), first),
                    () -> allocationService.allocate(f.org(), f.user(), second)));

            // 한쪽은 7개 전부, 다른 쪽은 남은 3개만 받는다. 누가 먼저인지는 정하지 않는다.
            assertThat(List.of(allocatedQuantity(first, f), allocatedQuantity(second, f)))
                    .as("round %d", round).containsExactlyInAnyOrder(7, 3);
            assertThat(results).extracting(AllocationRes.ResultDto::status)
                    .containsExactlyInAnyOrder(OutboundStatus.ALLOCATED, OutboundStatus.WAITING_STOCK);
            InventoryBalance balance = balance(f.stocks().getFirst().balance());
            assertThat(balance.getAvailableQuantity()).isZero();
            assertThat(balance.getAllocatedQuantity()).isEqualTo(10);
            // 거래 이력의 합계가 재고 변화와 같다.
            List<InventoryTransaction> history = history(f.stocks().getFirst().balance());
            assertThat(history).hasSize(2);
            assertThat(history.stream().mapToInt(InventoryTransaction::getAllocatedDelta).sum()).isEqualTo(10);
            assertThat(10 + history.stream().mapToInt(InventoryTransaction::getAvailableDelta).sum()).isZero();
        }
    }

    @Test
    void 같은_요청을_동시에_두_번_보내도_수량이_두_번_잡히지_않는다() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            Fixture f = fixture(1, 10);
            long orderId = order(f, 7);

            runTogether(List.of(
                    () -> allocationService.allocate(f.org(), f.user(), orderId),
                    () -> allocationService.allocate(f.org(), f.user(), orderId)));

            assertThat(allocatedQuantity(orderId, f)).as("round %d", round).isEqualTo(7);
            InventoryBalance balance = balance(f.stocks().getFirst().balance());
            assertThat(balance.getAvailableQuantity()).isEqualTo(3);
            assertThat(balance.getAllocatedQuantity()).isEqualTo(7);
            assertThat(history(f.stocks().getFirst().balance())).hasSize(1);
        }
    }

    @Test
    void 여러_상품을_공유하는_동시_요청도_교착_없이_끝난다() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            Fixture f = fixture(3, 10);
            long first = order(f, 6);
            long second = order(f, 6);
            long third = order(f, 6);

            runTogether(List.of(
                    () -> allocationService.allocate(f.org(), f.user(), first),
                    () -> allocationService.allocate(f.org(), f.user(), second),
                    () -> allocationService.allocate(f.org(), f.user(), third)));

            // 상품마다 10개 중 6개와 4개만 나가고 나머지 요청은 0개다. 초과 할당이 없어야 한다.
            for (Stock stock : f.stocks()) {
                InventoryBalance balance = balance(stock.balance());
                assertThat(balance.getAllocatedQuantity()).as("round %d", round).isEqualTo(10);
                assertThat(balance.getAvailableQuantity()).isZero();
                assertThat(history(stock.balance())).hasSize(2);
            }
            int total = allocatedQuantity(first, f) + allocatedQuantity(second, f) + allocatedQuantity(third, f);
            assertThat(total).isEqualTo(30);
        }
    }
}
