package com.foodlogistics.inventory.domain.inventoryBalance;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.Issue161MysqlRace;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransaction;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionRepository;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductService;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocationService;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import jakarta.persistence.EntityManager;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static com.foodlogistics.common.exception.ErrorCode.INVALID_REQUEST;
import static com.foodlogistics.common.exception.ErrorCode.INVALID_STATE;
import static com.foodlogistics.common.exception.ErrorCode.NOT_FOUND;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;

@SpringBootTest(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
        + "com.foodlogistics.inventory.domain.inventoryBalance.InventoryPutawayIntegrationTest$SqlTrace")
class InventoryPutawayIntegrationTest {
    @Autowired InventoryChangeService service;
    @Autowired ProductService issue161Products;
    @Autowired StorageLocationService issue161Locations;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @MockitoSpyBean InventoryTransactionRepository historyRepository;

    @Test
    void firstAndAdditionalPutawayCommitBalanceCapacityVersionAndHistory() {
        var f = fixture(100);
        put(f, f.lotA(), f.locationA(), 30, 101L);
        var first = read(f.locationA());
        assertThat(first.balances()).hasSize(1);
        assertStock(first, 30, 30, 1);
        assertHistory(first.history().getFirst(), first.balances().getFirst(), 30, 101L, f.actor());

        put(f, f.lotA(), f.locationA(), 20, 102L);
        var next = read(f.locationA());
        assertStock(next, 50, 50, 2);
        assertThat(next.balances()).hasSize(1);
        var balance = next.balances().getFirst();
        assertThat(balance.id()).isEqualTo(first.balances().getFirst().id());
        assertThat(balance.version()).isEqualTo(first.balances().getFirst().version() + 1);
        assertHistory(next.history().getLast(), balance, 20, 102L, f.actor());
    }

    @Test
    void separatesLotsAndLocationsWhileSummingSharedCapacity() {
        var f = fixture(100);
        put(f, f.lotA(), f.locationA(), 30, 201L);
        put(f, f.lotA(), f.locationB(), 10, 202L);
        put(f, f.lotB(), f.locationA(), 20, 203L);
        var a = read(f.locationA());
        var b = read(f.locationB());
        assertStock(a, 50, 50, 2);
        assertStock(b, 10, 10, 1);
        assertThat(a.balances()).extracting(Balance::lot).containsExactly(f.lotA(), f.lotB());
        assertThat(a.balances()).extracting(Balance::available).containsExactly(30, 20);
        assertThat(b.balances()).extracting(Balance::lot).containsExactly(f.lotA());
    }

    enum Rejection {
        ZERO(INVALID_REQUEST), NEGATIVE(INVALID_REQUEST), NULL_REFERENCE(INVALID_REQUEST),
        MISSING_LOT(NOT_FOUND), MISSING_LOCATION(NOT_FOUND), MISSING_ACTOR(NOT_FOUND),
        FOREIGN_ACTOR(NOT_FOUND), FOREIGN_LOT(NOT_FOUND), FOREIGN_LOCATION(NOT_FOUND),
        DELETED_WAREHOUSE(NOT_FOUND), INACTIVE_WAREHOUSE(INVALID_STATE),
        DELETED_LOCATION(NOT_FOUND), INACTIVE_LOCATION(INVALID_STATE),
        CHILLED_AT_AMBIENT(INVALID_REQUEST), FROZEN_AT_AMBIENT(INVALID_REQUEST),
        AMBIENT_AT_FROZEN(INVALID_REQUEST), ONE_OVER_CAPACITY(INVALID_STATE);

        final ErrorCode code;
        Rejection(ErrorCode code) { this.code = code; }
    }

    @ParameterizedTest
    @EnumSource(Rejection.class)
    void rejectsInvalidPutawayWithoutChangingAnyCandidateRows(Rejection rejection) {
        var f = fixture(100);
        put(f, f.lotA(), f.locationA(), 20, 300L);
        tx.executeWithoutResult(status -> {
            var warehouse = em.find(Warehouse.class, f.warehouse());
            var location = em.find(StorageLocation.class, f.locationA());
            switch (rejection) {
                case DELETED_WAREHOUSE -> warehouse.changeStatus(InventoryStatus.DELETED);
                case INACTIVE_WAREHOUSE -> warehouse.changeStatus(InventoryStatus.INACTIVE);
                case DELETED_LOCATION -> location.changeStatus(InventoryStatus.DELETED);
                case INACTIVE_LOCATION -> location.changeStatus(InventoryStatus.INACTIVE);
                default -> { }
            }
        });
        var locations = List.of(f.locationA(), f.locationB(), f.frozenLocation(), f.foreignLocation());
        var before = locations.stream().map(this::read).toList();
        long lot = switch (rejection) {
            case MISSING_LOT -> Long.MAX_VALUE;
            case FOREIGN_LOT -> f.foreignLot();
            case CHILLED_AT_AMBIENT -> f.chilledLot();
            case FROZEN_AT_AMBIENT -> f.frozenLot();
            default -> f.lotA();
        };
        long location = switch (rejection) {
            case MISSING_LOCATION -> Long.MAX_VALUE;
            case FOREIGN_LOCATION -> f.foreignLocation();
            case AMBIENT_AT_FROZEN -> f.frozenLocation();
            default -> f.locationA();
        };
        long actor = switch (rejection) {
            case MISSING_ACTOR -> Long.MAX_VALUE;
            case FOREIGN_ACTOR -> f.foreignActor();
            default -> f.actor();
        };
        int units = switch (rejection) {
            case ZERO -> 0;
            case NEGATIVE -> -1;
            case ONE_OVER_CAPACITY -> 81;
            default -> 1;
        };
        Long reference = rejection == Rejection.NULL_REFERENCE ? null : 301L;
        var error = assertThrows(ApiException.class, () -> service.putaway(f.org(), lot, location, units, reference, actor));
        assertThat(error.getErrorCode()).isEqualTo(rejection.code);
        assertThat(locations.stream().map(this::read).toList()).isEqualTo(before);
    }

    @Test
    void exactCapacityAndIntMaxSucceedThenOneMoreIsRejected() {
        for (int capacity : new int[]{100, Integer.MAX_VALUE}) {
            var f = fixture(capacity);
            put(f, f.lotA(), f.locationA(), capacity, 401L);
            var before = read(f.locationA());
            assertStock(before, capacity, capacity, 1);
            var error = assertThrows(ApiException.class, () -> put(f, f.lotB(), f.locationA(), 1, 402L));
            assertThat(error.getErrorCode()).isEqualTo(INVALID_STATE);
            assertThat(read(f.locationA())).isEqualTo(before);
        }
    }

    @Test
    void availableQuantityOverflowRollsBackCapacityEvenWithInconsistentStartingData() {
        var f = fixture(Integer.MAX_VALUE);
        put(f, f.lotA(), f.locationA(), 1, 410L);
        tx.executeWithoutResult(status -> jdbc.update(
                "update inventory_balance_tb set available_quantity=? where storage_location_id=?",
                Integer.MAX_VALUE, f.locationA()));
        var before = read(f.locationA());
        assertThrows(ArithmeticException.class, () -> put(f, f.lotA(), f.locationA(), 1, 411L));
        assertThat(read(f.locationA())).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void historyFailureRollsBackAlreadyFlushedWrites(boolean existing) {
        var f = fixture(100);
        if (existing) {
            put(f, f.lotA(), f.locationA(), 20, 501L);
        }
        var before = read(f.locationA());
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isFalse();
            em.flush();
            var pending = readRows(f.locationA());
            assertThat(pending.used()).isEqualTo(before.used() + 30);
            assertThat(pending.balances()).hasSize(1);
            assertThat(pending.balances().getFirst().available()).isEqualTo(before.used() + 30);
            if (existing) {
                assertThat(pending.balances().getFirst().version()).isGreaterThan(before.balances().getFirst().version());
            }
            assertThat(pending.history()).isEqualTo(before.history());
            throw new InjectedFailure();
        }).when(historyRepository).save(any(InventoryTransaction.class));

        assertThrows(InjectedFailure.class, () -> put(f, f.lotA(), f.locationA(), 30, 502L));
        assertThat(read(f.locationA())).isEqualTo(before);
    }

    @Test
    void outerWriteTransactionRollbackUndoesStockCapacityAndHistory() {
        var f = fixture(100);
        put(f, f.lotA(), f.locationA(), 20, 601L);
        var before = read(f.locationA());
        assertThrows(InjectedFailure.class, () -> tx.executeWithoutResult(status -> {
            put(f, f.lotA(), f.locationA(), 30, 602L);
            em.flush();
            assertStock(readRows(f.locationA()), 50, 50, 2);
            throw new InjectedFailure();
        }));
        assertThat(read(f.locationA())).isEqualTo(before);
    }

    @Test
    void duplicateCompletionReferenceIsAppliedTwiceByInternalService() {
        var f = fixture(100);
        put(f, f.lotA(), f.locationA(), 30, 701L);
        put(f, f.lotA(), f.locationA(), 30, 701L);
        var result = read(f.locationA());
        assertStock(result, 60, 60, 2);
        assertThat(result.balances()).hasSize(1);
        assertThat(result.history()).extracting(History::reference).containsExactly(701L, 701L);
        System.out.println("PUTAWAY_DUPLICATE reapplication=60 histories=2");
    }

    enum Race { CAPACITY, FIRST_CREATE, EXISTING, DIFFERENT_LOT }

    @ParameterizedTest
    @EnumSource(Race.class)
    @EnabledIfEnvironmentVariable(named = "PUTAWAY_MYSQL_RACES", matches = "true")
    void mysqlConcurrentPutawayMustPreserveRequestedOutcome(Race scenario) throws Exception {
        var targetErrors = new ArrayList<String>();
        for (int attempt = 1; attempt <= 10; attempt++) {
            var f = fixture(scenario == Race.CAPACITY ? 100 : 200);
            int initial = scenario == Race.EXISTING ? 20 : 0;
            if (initial > 0) {
                put(f, f.lotA(), f.locationA(), initial, 800L);
            }
            int aUnits = scenario == Race.CAPACITY ? 70 : 30;
            int bUnits = scenario == Race.CAPACITY ? 80 : 40;
            long bLot = scenario == Race.DIFFERENT_LOT ? f.lotB() : f.lotA();
            var race = runOverlapping(f, aUnits, bUnits, bLot);
            var actual = read(f.locationA());
            String line = "PUTAWAY_RACE %s run=%d isolation=%s separate=%s lockWait=%s sqlForUpdate=%s A=%s B=%s rows=%d used=%d available=%d histories=%d"
                    .formatted(scenario, attempt, race.isolation(), race.separateConnections(), race.waitObserved(),
                            race.lockingReads(), race.a(), race.b(), actual.balances().size(), actual.used(),
                            actual.balances().stream().mapToLong(Balance::available).sum(), actual.history().size());
            System.out.println(line);
            assertThat(race.isolation()).isEqualTo("REPEATABLE-READ");
            assertThat(race.separateConnections() && race.waitObserved() && race.lockingReads()).isTrue();
            assertThat(race.a()).isEqualTo("SUCCESS");
            boolean bPassed = race.b().equals("SUCCESS");
            int committed = initial + aUnits + (bPassed ? bUnits : 0);
            assertStock(actual, committed, committed, (initial == 0 ? 1 : 2) + (bPassed ? 1 : 0));
            assertThat(actual.used()).isLessThanOrEqualTo(scenario == Race.CAPACITY ? 100 : 200);
            assertThat(actual.history()).filteredOn(history -> history.reference() == 801L)
                    .extracting(History::available).containsExactly(aUnits);
            assertThat(actual.history()).filteredOn(history -> history.reference() == 802L)
                    .hasSize(bPassed ? 1 : 0);
            assertThat(actual.balances()).extracting(Balance::lot).doesNotHaveDuplicates();

            boolean expected = scenario == Race.CAPACITY ? race.b().equals("API_INVALID_STATE") : bPassed;
            if (!expected) {
                targetErrors.add(line);
            } else if (scenario == Race.DIFFERENT_LOT) {
                assertThat(actual.balances()).extracting(Balance::lot).containsExactly(f.lotA(), f.lotB());
                assertThat(actual.balances()).extracting(Balance::available).containsExactly(aUnits, bUnits);
            }
        }
        assertThat(targetErrors).as("MySQL requested outcomes that failed across ten repetitions").isEmpty();
    }

    @ParameterizedTest(name = "{0}, existing zero row={1}, repetition={2}")
    @org.junit.jupiter.params.provider.CsvSource({
            "A,false,1", "A,false,2", "A,false,3", "A,true,1", "A,true,2", "A,true,3",
            "B,false,1", "B,false,2", "B,false,3", "B,true,1", "B,true,2", "B,true,3",
            "C,false,1", "C,false,2", "C,false,3", "C,true,1", "C,true,2", "C,true,3",
            "D,false,1", "D,false,2", "D,false,3", "D,true,1", "D,true,2", "D,true,3"
    })
    @EnabledIfEnvironmentVariable(named = "ISSUE161_MYSQL", matches = "true")
    void issue161DeleteVersusPutaway(String scenario, boolean existing, int repetition) throws Exception {
        assertThat(jdbc.queryForObject("select database()", String.class)).isEqualTo("wms_issue161_test");
        var f = fixture(100);
        long product = jdbc.queryForObject("select product_id from inventory_lot_tb where id=?", Long.class, f.lotA());
        tx.executeWithoutResult(s -> {
            em.find(Product.class, product).changeStatus(InventoryStatus.ACTIVE);
            if (existing) {
                save(InventoryBalance.builder()
                        .inventoryLot(em.getReference(InventoryLot.class, f.lotA()))
                        .storageLocation(em.getReference(StorageLocation.class, f.locationA())).build());
            }
        });
        var before = read(f.locationA());
        assertStock(before, 0, 0, 0);
        assertThat(before.balances()).hasSize(existing ? 1 : 0);
        boolean productDeletion = scenario.equals("A") || scenario.equals("B");
        boolean deleteFirst = scenario.equals("A") || scenario.equals("C");
        Runnable deletion = productDeletion
                ? () -> issue161Products.deleteProduct(product, f.org())
                : () -> issue161Locations.deleteStorageLocation(f.org(), f.warehouse(), f.locationA());
        Runnable putaway = () -> put(f, f.lotA(), f.locationA(), 10, 161L);
        var race = Issue161MysqlRace.run(jdbc,
                () -> traced(deleteFirst ? deletion : putaway).code(),
                () -> traced(deleteFirst ? putaway : deletion).code());
        var after = read(f.locationA());
        String productStatus = jdbc.queryForObject("select status from product where id=?", String.class, product);
        String locationStatus = jdbc.queryForObject("select status from storage_location where id=?",
                String.class, f.locationA());
        System.out.printf("ISSUE161_CASE %s existing=%s run=%d product=%s location=%s stock=%s%n",
                scenario, existing, repetition, productStatus, locationStatus, after);
        assertThat(race.lock()).matches(productDeletion ? "product:.*" : "(storage_location|warehouse):.*");
        assertThat(race.leader()).isEqualTo("SUCCESS");
        assertThat(race.follower()).isEqualTo(deleteFirst ? "API_NOT_FOUND" : "API_CONFLICT");
        assertThat(productStatus).isEqualTo(deleteFirst && productDeletion ? "DELETED" : "ACTIVE");
        assertThat(locationStatus).isEqualTo(deleteFirst && !productDeletion ? "DELETED" : "ACTIVE");
        if (deleteFirst) {
            assertThat(after).isEqualTo(before);
        } else {
            assertStock(after, 10, 10, 1);
            assertThat(after.balances()).hasSize(1);
            var balance = after.balances().getFirst();
            assertThat(balance.lot()).isEqualTo(f.lotA());
            if (existing) {
                assertThat(balance.id()).isEqualTo(before.balances().getFirst().id());
                assertThat(balance.version()).isEqualTo(before.balances().getFirst().version() + 1);
            }
            assertHistory(after.history().getFirst(), balance, 10, 161L, f.actor());
        }
    }

    private RaceResult runOverlapping(Fixture f, int aUnits, int bUnits, long bLot) throws Exception {
        var winnerHasWritten = new CountDownLatch(1);
        var releaseWinner = new CountDownLatch(1);
        var aConnection = new AtomicLong();
        var bConnection = new AtomicLong();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> traced(() -> tx.executeWithoutResult(status -> {
                aConnection.set(connectionId());
                put(f, f.lotA(), f.locationA(), aUnits, 801L);
                winnerHasWritten.countDown();
                await(releaseWinner);
            })));
            try {
                await(winnerHasWritten);
                var b = executor.submit(() -> traced(() -> tx.executeWithoutResult(status -> {
                    bConnection.set(connectionId());
                    put(f, bLot, f.locationA(), bUnits, 802L);
                })));
                boolean waiting = waitForLocationLock();
                releaseWinner.countDown();
                var first = a.get(15, TimeUnit.SECONDS);
                var second = b.get(15, TimeUnit.SECONDS);
                String isolation = jdbc.queryForObject("select @@transaction_isolation", String.class);
                return new RaceResult(first.code(), second.code(), isolation,
                        aConnection.get() > 0 && bConnection.get() > 0 && aConnection.get() != bConnection.get(),
                        waiting, first.forUpdate() && second.forUpdate());
            } finally {
                releaseWinner.countDown();
            }
        }
    }

    private boolean waitForLocationLock() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        do {
            Integer waits = jdbc.queryForObject("""
                    select count(*) from performance_schema.data_lock_waits w
                    join performance_schema.data_locks l
                      on l.engine = w.engine and l.engine_lock_id = w.requesting_engine_lock_id
                    where l.object_schema = database() and l.object_name in ('storage_location', 'warehouse')
                    """, Integer.class);
            if (waits != null && waits > 0) {
                return true;
            }
            Thread.sleep(25);
        } while (System.nanoTime() < deadline);
        return false;
    }

    private long connectionId() {
        assertThat(jdbc.queryForObject("select @@transaction_isolation", String.class)).isEqualTo("REPEATABLE-READ");
        return jdbc.queryForObject("select connection_id()", Long.class);
    }

    private Attempt traced(Runnable call) {
        SqlTrace.lockingLocationRead.set(false);
        try {
            String result = "SUCCESS";
            try {
                call.run();
            } catch (RuntimeException error) {
                result = failureCode(error);
            }
            return new Attempt(result, SqlTrace.lockingLocationRead.get());
        } finally {
            SqlTrace.lockingLocationRead.remove();
        }
    }

    private static String failureCode(Throwable failure) {
        for (Throwable current = failure; current != null; current = current.getCause()) {
            if (current instanceof ApiException api) {
                return "API_" + api.getErrorCode().name();
            }
            if (current instanceof org.springframework.dao.OptimisticLockingFailureException
                    || current instanceof org.hibernate.StaleObjectStateException
                    || current instanceof jakarta.persistence.OptimisticLockException) {
                return "OPTIMISTIC_LOCK";
            }
            if (current instanceof SQLException sql) {
                return "SQL_" + sql.getErrorCode();
            }
        }
        return failure.getClass().getSimpleName();
    }

    private static void await(CountDownLatch gate) {
        try {
            if (!gate.await(12, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for transaction gate");
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(error);
        }
    }

    public static class SqlTrace implements StatementInspector {
        private static final ThreadLocal<Boolean> lockingLocationRead = new ThreadLocal<>();

        @Override
        public String inspect(String sql) {
            Issue161MysqlRace.inspect(sql);
            if (lockingLocationRead.get() != null && sql.contains("storage_location") && sql.contains("for update")) {
                lockingLocationRead.set(true);
            }
            return sql;
        }
    }

    private void assertStock(State state, int used, long available, int count) {
        assertThat(state.used()).isEqualTo(used);
        assertThat(state.balances()).allMatch(row -> row.allocated() == 0 && row.quarantined() == 0);
        assertThat(state.balances().stream().mapToLong(Balance::available).sum()).isEqualTo(available);
        assertThat(state.history()).hasSize(count);
        assertThat(state.history().stream().mapToLong(History::available).sum()).isEqualTo(available);
        for (var balance : state.balances()) {
            assertThat(state.history().stream().filter(row -> row.balance() == balance.id())
                    .mapToLong(History::available).sum()).isEqualTo(balance.available());
        }
    }

    private void assertHistory(History row, Balance balance, int units, long reference, long actor) {
        assertThat(row.balance()).isEqualTo(balance.id());
        assertThat(row.type()).isEqualTo("PUTAWAY");
        assertThat(row.available()).isEqualTo(units);
        assertThat(row.allocated()).isZero();
        assertThat(row.quarantined()).isZero();
        assertThat(row.referenceType()).isEqualTo("PUTAWAY_LINE");
        assertThat(row.reference()).isEqualTo(reference);
        assertThat(row.actor()).isEqualTo(actor);
        assertThat(row.createdAt()).isNotNull();
    }

    private State read(long location) {
        return tx.execute(status -> readRows(location));
    }

    private State readRows(long location) {
        int used = jdbc.queryForObject("select used_capacity from storage_location where id=?", Integer.class, location);
        var balances = jdbc.query("""
                select id, inventory_lot_id, available_quantity, allocated_quantity, quarantined_quantity, version
                from inventory_balance_tb where storage_location_id=? order by id
                """, (rs, n) -> new Balance(rs.getLong(1), rs.getLong(2), rs.getInt(3), rs.getInt(4),
                rs.getInt(5), rs.getLong(6)), location);
        var history = jdbc.query("""
                select t.id, t.inventory_balance_id, t.type, t.available_delta, t.allocated_delta, t.quarantined_delta,
                       t.reference_type, t.reference_id, t.created_by, t.created_at
                from inventory_transaction_tb t
                join inventory_balance_tb b on b.id=t.inventory_balance_id
                where b.storage_location_id=? order by t.id
                """, (rs, n) -> new History(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getInt(4), rs.getInt(5),
                rs.getInt(6), rs.getString(7), rs.getLong(8), rs.getLong(9), rs.getTimestamp(10)), location);
        return new State(used, balances, history);
    }

    private void put(Fixture f, long lot, long location, int units, long reference) {
        assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isFalse();
        service.putaway(f.org(), lot, location, units, reference, f.actor());
    }

    private Fixture fixture(int capacity) {
        return tx.execute(status -> {
            String suffix = UUID.randomUUID().toString();
            var org = save(new Organization("Putaway " + suffix));
            var other = save(new Organization("Foreign putaway " + suffix));
            var actor = save(new User(null, suffix + "-a", "unused-test-hash", "Tester", org, UserStatus.ACTIVE));
            var foreignActor = save(new User(null, suffix + "-b", "unused-test-hash", "Tester", other, UserStatus.ACTIVE));
            var warehouse = save(Warehouse.builder().organization(org).code("W").name("Test").build());
            var external = save(Warehouse.builder().organization(other).code("W").name("Foreign").build());
            return new Fixture(org.getId(), actor.getId(), foreignActor.getId(), warehouse.getId(),
                    lot(org, "A", StorageType.AMBIENT), lot(org, "B", StorageType.AMBIENT),
                    lot(org, "C", StorageType.CHILLED), lot(org, "F", StorageType.FROZEN),
                    lot(other, "A", StorageType.AMBIENT),
                    location(warehouse, "A", StorageType.AMBIENT, capacity),
                    location(warehouse, "B", StorageType.AMBIENT, capacity),
                    location(warehouse, "F", StorageType.FROZEN, capacity),
                    location(external, "A", StorageType.AMBIENT, capacity));
        });
    }

    private long lot(Organization org, String code, StorageType type) {
        var product = save(Product.builder().organization(org).sku(code).name(code).storageType(type).build());
        var date = LocalDate.now();
        return save(new InventoryLot(product, code, date, date.plusMonths(1))).getId();
    }

    private long location(Warehouse warehouse, String code, StorageType type, int capacity) {
        return save(StorageLocation.builder().warehouse(warehouse).code(code).storageType(type).capacity(capacity).build())
                .getId();
    }

    private <T> T save(T entity) {
        em.persist(entity);
        return entity;
    }

    private record Fixture(long org, long actor, long foreignActor, long warehouse, long lotA, long lotB,
                           long chilledLot, long frozenLot, long foreignLot, long locationA, long locationB,
                           long frozenLocation, long foreignLocation) {}
    private record Balance(long id, long lot, int available, int allocated, int quarantined, long version) {}
    private record History(long id, long balance, String type, int available, int allocated, int quarantined,
                           String referenceType, long reference, long actor, java.sql.Timestamp createdAt) {}
    private record State(int used, List<Balance> balances, List<History> history) {}
    private record Attempt(String code, boolean forUpdate) {}
    private record RaceResult(String a, String b, String isolation, boolean separateConnections,
                              boolean waitObserved, boolean lockingReads) {}
    private static class InjectedFailure extends RuntimeException {}
}
