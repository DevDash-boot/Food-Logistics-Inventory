package com.foodlogistics.inventory.domain.inventoryBalance;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import jakarta.persistence.EntityManager;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.datasource.hikari.maximum-pool-size=13",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector="
                + "com.foodlogistics.inventory.domain.inventoryBalance.InventoryPutawayMySqlRetest$LockTrace"
})
@EnabledIfEnvironmentVariable(named = "PUTAWAY_MYSQL_RACES", matches = "true")
class InventoryPutawayMySqlRetest {
    @Autowired InventoryChangeService service;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    @Test
    void tenIndependentRequestsApplyToOneBalance() throws Exception {
        var f = fixture();
        var ready = new CountDownLatch(10);
        var start = new CountDownLatch(1);
        Set<Long> connections = ConcurrentHashMap.newKeySet();
        var futures = new ArrayList<Future<Attempt>>();
        try (var pool = Executors.newFixedThreadPool(10)) {
            for (long i = 1; i <= 10; i++) {
                long reference = i;
                futures.add(pool.submit(() -> trace(() -> tx.executeWithoutResult(status -> {
                    connections.add(connection());
                    assertThat(units(f)).isEmpty();
                    ready.countDown();
                    await(start);
                    putaway(f, 10, reference);
                }))));
            }
            try {
                await(ready);
            } finally {
                start.countDown();
            }
            var attempts = new ArrayList<Attempt>();
            for (var future : futures) {
                attempts.add(future.get(20, TimeUnit.SECONDS));
            }
            var state = read(f);
            System.out.printf("PUTAWAY_BURST connections=%d outcomes=%s used=%d balances=%s history=%d%n",
                    connections.size(), attempts.stream().map(Attempt::outcome).toList(),
                    state.used(), state.available(), state.references().size());
            assertThat(connections).hasSize(10);
            assertThat(attempts).allSatisfy(attempt -> {
                assertThat(attempt.outcome()).isEqualTo("SUCCESS");
                assertLockOrder(attempt);
            });
            assertThat(state.available()).containsExactly(100);
            assertThat(state.used()).isEqualTo(100);
            assertThat(state.references()).containsExactlyElementsOf(
                    java.util.stream.LongStream.rangeClosed(1, 10).boxed().toList());
            assertThat(state.historyUnits()).isEqualTo(100);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void callerSnapshotAndPreviouslyManagedBalanceAreDiagnosedSeparately(boolean preloadEntity) throws Exception {
        var f = fixture();
        putaway(f, 20, 100L);
        long balanceId = jdbc.queryForObject(
                "select id from inventory_balance_tb where storage_location_id=?", Long.class, f.location());
        var written = new CountDownLatch(1);
        var commit = new CountDownLatch(1);
        var aConnection = new AtomicLong();
        var bConnection = new AtomicLong();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> trace(() -> tx.executeWithoutResult(status -> {
                aConnection.set(connection());
                putaway(f, 30, 101L);
                em.flush();
                written.countDown();
                await(commit);
            })));
            Attempt first;
            Attempt second;
            List<String> records;
            boolean waited;
            try {
                await(written);
                var b = pool.submit(() -> trace(() -> tx.executeWithoutResult(status -> {
                    bConnection.set(connection());
                    if (preloadEntity) {
                        var stale = em.find(InventoryBalance.class, balanceId);
                        assertThat(em.contains(stale)).isTrue();
                        assertThat(stale.getAvailableQuantity()).isEqualTo(20);
                    } else {
                        assertThat(units(f)).containsExactly(20);
                    }
                    putaway(f, 40, 102L);
                })));
                waited = awaitWait(aConnection, bConnection);
                records = recordLocks(aConnection.get());
                commit.countDown();
                first = a.get(20, TimeUnit.SECONDS);
                second = b.get(20, TimeUnit.SECONDS);
            } finally {
                commit.countDown();
            }
            var state = read(f);
            var remaining = recordLocks(aConnection.get());
            System.out.printf("PUTAWAY_CALLER managed=%s wait=%s before=%s after=%s A=%s B=%s queryOrder=%s used=%d balances=%s refs=%s%n",
                    preloadEntity, waited, records, remaining, first.outcome(), second.outcome(),
                    second.lockOrder(), state.used(), state.available(), state.references());
            assertThat(waited).isTrue();
            assertThat(aConnection.get()).isPositive().isNotEqualTo(bConnection.get());
            assertThat(records).anyMatch(lock -> lock.startsWith("storage_location:X"));
            assertThat(remaining).isEmpty();
            assertLockOrder(first);
            assertLockOrder(second);
            assertThat(first.outcome()).isEqualTo("SUCCESS");
            assertThat(state.available()).containsExactly(state.used());
            assertThat(state.historyUnits()).isEqualTo(state.used());
            if (!second.outcome().equals("SUCCESS")) {
                assertThat(state.used()).isEqualTo(50);
                assertThat(state.references()).containsExactly(100L, 101L);
            }
            assertThat(second.outcome()).as("caller retained a managed balance: %s", preloadEntity).isEqualTo("SUCCESS");
            assertThat(state.used()).isEqualTo(90);
            assertThat(state.references()).containsExactly(100L, 101L, 102L);
        }
    }

    private void assertLockOrder(Attempt attempt) {
        assertThat(attempt.lockOrder()).containsExactly("location", "balance");
    }

    private boolean awaitWait(AtomicLong blocker, AtomicLong waiter) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(7);
        do {
            if (waiter.get() != 0 && jdbc.queryForObject("""
                    select count(*) from performance_schema.data_lock_waits w
                    join performance_schema.threads b on b.thread_id=w.blocking_thread_id
                    join performance_schema.threads r on r.thread_id=w.requesting_thread_id
                    where b.processlist_id=? and r.processlist_id=?
                    """, Integer.class, blocker.get(), waiter.get()) > 0) {
                return true;
            }
            Thread.sleep(25);
        } while (System.nanoTime() < end);
        return false;
    }

    private List<String> recordLocks(long connection) {
        return jdbc.queryForList("""
                select distinct concat(l.object_name, ':', l.lock_mode)
                from performance_schema.data_locks l
                join performance_schema.threads t on t.thread_id=l.thread_id
                where t.processlist_id=? and l.object_schema=database()
                      and l.lock_type='RECORD' and l.lock_status='GRANTED'
                order by 1
                """, String.class, connection);
    }

    private long connection() {
        assertThat(jdbc.queryForObject("select @@transaction_isolation", String.class)).isEqualTo("REPEATABLE-READ");
        return jdbc.queryForObject("select connection_id()", Long.class);
    }

    private List<Integer> units(Fixture f) {
        return jdbc.queryForList("select available_quantity from inventory_balance_tb where storage_location_id=?",
                Integer.class, f.location());
    }

    private State read(Fixture f) {
        return tx.execute(status -> new State(
                jdbc.queryForObject("select used_capacity from storage_location where id=?", Integer.class, f.location()),
                units(f),
                jdbc.queryForList("""
                        select t.reference_id from inventory_transaction_tb t join inventory_balance_tb b
                          on b.id=t.inventory_balance_id where b.storage_location_id=? order by t.reference_id
                        """, Long.class, f.location()),
                jdbc.queryForObject("""
                        select coalesce(sum(t.available_delta),0) from inventory_transaction_tb t
                        join inventory_balance_tb b on b.id=t.inventory_balance_id where b.storage_location_id=?
                        """, Integer.class, f.location())));
    }

    private void putaway(Fixture f, int quantity, long reference) {
        service.putaway(f.org(), f.lot(), f.location(), quantity, reference, f.actor());
    }

    private Fixture fixture() {
        return tx.execute(status -> {
            String key = UUID.randomUUID().toString();
            var org = save(new Organization("Putaway retest " + key));
            var actor = save(new User(null, key, "unused-test-hash", "Tester", org, UserStatus.ACTIVE));
            var product = save(Product.builder().organization(org).name("Test").sku(key)
                    .storageType(StorageType.AMBIENT).build());
            var lot = save(new InventoryLot(product, key, LocalDate.now(), LocalDate.now().plusDays(5)));
            var warehouse = save(Warehouse.builder().organization(org).code("W").name("Test").build());
            var location = save(StorageLocation.builder().warehouse(warehouse).code("L")
                    .storageType(StorageType.AMBIENT).capacity(120).build());
            return new Fixture(org.getId(), actor.getId(), lot.getId(), location.getId());
        });
    }

    private <T> T save(T entity) {
        em.persist(entity);
        return entity;
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(12, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(failure);
        }
    }

    private static Attempt trace(Runnable work) {
        var order = new ArrayList<String>();
        LockTrace.active.set(order);
        try {
            work.run();
            return new Attempt("SUCCESS", List.copyOf(order));
        } catch (RuntimeException failure) {
            var outcome = failure.getClass().getSimpleName();
            for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                if (cause instanceof SQLException sql) {
                    outcome = "SQL_" + sql.getErrorCode();
                    break;
                }
            }
            return new Attempt(outcome, List.copyOf(order));
        } finally {
            LockTrace.active.remove();
        }
    }

    public static class LockTrace implements StatementInspector {
        private static final ThreadLocal<List<String>> active = new ThreadLocal<>();

        @Override
        public String inspect(String sql) {
            var order = active.get();
            String normalized = sql.toLowerCase(Locale.ROOT);
            if (order != null && normalized.contains("for update")) {
                if (normalized.contains("from storage_location ")) {
                    order.add("location");
                } else if (normalized.contains("from inventory_balance_tb ")) {
                    order.add("balance");
                }
            }
            return sql;
        }
    }

    private record Fixture(long org, long actor, long lot, long location) {}
    private record Attempt(String outcome, List<String> lockOrder) {}
    private record State(int used, List<Integer> available, List<Long> references, int historyUnits) {}
}
