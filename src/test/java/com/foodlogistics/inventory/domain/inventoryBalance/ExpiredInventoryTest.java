package com.foodlogistics.inventory.domain.inventoryBalance;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.inventory.domain.inventoryBalance.dto.InventoryBalanceResponse.ListItem;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransaction;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionType;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalanceFilter.EXPIRED;
import static com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalanceFilter.QUARANTINED;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "spring.jpa.properties.hibernate.generate_statistics=true"
})
class ExpiredInventoryTest {
    @Autowired EntityManager em;
    @Autowired JdbcTemplate jdbc;
    @Autowired InventoryBalanceService service;
    @Autowired TransactionTemplate transaction;
    @Autowired PasswordEncoder encoder;
    @LocalServerPort int port;

    @Test
    @Transactional
    void expiredPagesUseTwoStatementsAndKeepStockAndHistoryUnchanged() {
        var seeded = seed(todayInSeoul(), encoder.encode(UUID.randomUUID().toString()));
        em.flush();
        em.clear();

        var before = snapshot();
        var stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        long statements = stats.getPrepareStatementCount();
        var first = service.getInventoryBalances(seeded.ownerId(), 0, EXPIRED);
        em.flush();
        assertThat(stats.getPrepareStatementCount() - statements).isEqualTo(2);
        assertThat(first.page()).isZero();
        assertThat(first.size()).isEqualTo(20);
        assertThat(first.content()).containsExactlyElementsOf(seeded.expired().subList(0, 20));
        assertThat(first.totalElements()).isEqualTo(21);
        assertThat(first.totalPages()).isEqualTo(2);

        var second = service.getInventoryBalances(seeded.ownerId(), 1, EXPIRED);
        assertThat(second.page()).isEqualTo(1);
        assertThat(second.content()).containsExactly(seeded.expired().getLast());
        assertThat(second.totalElements()).isEqualTo(21);
        assertThat(second.totalPages()).isEqualTo(2);
        assertThat(service.getInventoryBalances(seeded.ownerId(), 2, EXPIRED).content()).isEmpty();
        assertThat(service.getInventoryBalances(seeded.otherId(), 0, EXPIRED).content())
                .containsExactly(seeded.foreign());

        var empty = service.getInventoryBalances(seeded.emptyId(), 0, EXPIRED);
        assertThat(empty.content()).isEmpty();
        assertThat(empty.totalElements()).isZero();
        assertThat(empty.totalPages()).isZero();

        var all = service.getInventoryBalances(seeded.ownerId(), 0, null);
        assertThat(all.totalElements()).isEqualTo(25);
        assertThat(all.totalPages()).isEqualTo(2);
        assertThat(service.getInventoryBalances(seeded.ownerId(), 1, null).content())
                .containsExactly(seeded.expired().getLast(), seeded.zero(), seeded.today(), seeded.tomorrow(), seeded.far());
        assertThat(service.getInventoryBalances(seeded.ownerId(), 0, QUARANTINED).content())
                .containsExactly(seeded.expired().get(2), seeded.tomorrow());
        assertThat(service.getExpiringInventory(seeded.ownerId(), 0).content())
                .containsExactly(seeded.today(), seeded.tomorrow());
        assertThat(service.getLotDetail(seeded.ownerId(), "EX-SHARED").totalQuantity()).isEqualTo(12);

        em.flush();
        assertThat(before.history()).hasSize(2);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "EXPIRED_COLLECTION", matches = ".+")
    void postmanExercisesRealEndpointAndChecksReadOnlyEffects() throws Exception {
        var today = todayInSeoul();
        String password = UUID.randomUUID().toString().replace("-", "");
        var seeded = transaction.execute(status -> seed(today, encoder.encode(password)));
        var before = snapshot();
        String ids = seeded.expired().stream().map(row -> row.id().toString()).collect(Collectors.joining(","));
        var process = new ProcessBuilder("postman", "collection", "run", System.getenv("EXPIRED_COLLECTION"),
                "--env-var", "port=" + port, "--env-var", "pwd=" + password,
                "--env-var", "today=" + today, "--env-var", "yesterday=" + today.minusDays(1),
                "--env-var", "tomorrow=" + today.plusDays(1), "--env-var", "old=" + today.minusYears(2),
                "--env-var", "expiredIds=" + ids, "--env-var", "foreignId=" + seeded.foreign().id(),
                "--env-var", "zeroId=" + seeded.zero().id(), "--env-var", "todayId=" + seeded.today().id(),
                "--env-var", "tomorrowId=" + seeded.tomorrow().id(), "--env-var", "farId=" + seeded.far().id(),
                "--ignore-redirects", "--no-report-events", "--disable-unicode",
                "--timeout", "45000", "--timeout-request", "10000", "--timeout-script", "5000")
                .redirectErrorStream(true).start();
        var results = new ArrayList<String>();
        try {
            try (var lines = process.inputReader().lines()) {
                lines.map(String::strip)
                        .filter(line -> line.matches("(Pass|Fail) +EXPIRED_[A-Z0-9_]+")
                                || line.matches("[|] +(requests|assertions) +[|] +[0-9]+ +[|] +[0-9]+ +[|]"))
                        .forEach(results::add);
            }
            assertThat(process.waitFor(55, TimeUnit.SECONDS)).isTrue();
            results.forEach(System.out::println);
            assertThat(process.exitValue()).as("Postman CLI exit code").isZero();
            assertThat(results).anyMatch(line -> line.matches("[|] +assertions +[|] +[1-9][0-9]* +[|] +0 +[|]"));
            assertThat(before.history()).hasSize(2);
            assertThat(snapshot()).isEqualTo(before);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private Fixture seed(LocalDate today, String passwordHash) {
        var owner = save(new Organization("Expired owner"));
        var other = save(new Organization("Expired other"));
        var empty = save(new Organization("Expired empty"));
        var actor = save(new User(null, "expired-a", passwordHash, "Tester", owner, UserStatus.ACTIVE));
        var foreignActor = save(new User(null, "expired-b", passwordHash, "Tester", other, UserStatus.ACTIVE));
        save(new User(null, "expired-c", passwordHash, "Tester", empty, UserStatus.ACTIVE));

        var main = warehouse(owner, "EXP-MAIN");
        var external = warehouse(other, "EXP-OTHER");
        var strict = product(owner, "EXP-STRICT", 0, 60);
        var wide = product(owner, "EXP-WIDE", 90, 0);
        var shared = lot(strict, "EX-SHARED", today.minusDays(1));
        var rows = new ArrayList<ListItem>();
        rows.add(row(shared, main, "EX-AVAILABLE", 3, 0, 0));
        rows.add(row(shared, main, "EX-ALLOCATED", 0, 4, 0));
        rows.add(row(shared, main, "EX-QUARANTINED", 0, 0, 5));
        rows.add(row(lot(wide, "EX-OLD", today.minusYears(2)), main, "EX-OLD", 6, 0, 0));
        for (int i = 0; i < 17; i++) {
            String key = "EX-ROW" + i;
            var product = product(owner, key, 7, 1);
            rows.add(row(lot(product, key, today.minusDays(i + 2)), warehouse(owner, key), key, 1, 0, 0));
        }
        var zero = row(lot(strict, "EX-ZERO", today.minusDays(1)), main, "EX-ZERO", 0, 0, 0);
        var current = row(lot(strict, "EX-TODAY", today), main, "EX-TODAY", 1, 0, 0);
        var tomorrow = row(lot(wide, "EX-TOMORROW", today.plusDays(1)), main, "EX-TOMORROW", 0, 0, 2);
        var far = row(lot(strict, "EX-FAR", today.plusDays(30)), main, "EX-FAR", 1, 0, 0);
        var foreignLot = lot(product(other, "EX-FOREIGN", 7, 1), "EX-FOREIGN", today.minusDays(1));
        var foreign = row(foreignLot, external, "EX-FOREIGN", 8, 0, 0);
        row(foreignLot, main, "EX-WRONG-PRODUCT", 0, 0, 8);
        row(shared, external, "EX-WRONG-WAREHOUSE", 0, 0, 8);
        save(history(rows.getFirst(), actor));
        save(history(rows.getFirst(), foreignActor));
        return new Fixture(owner.getId(), other.getId(), empty.getId(), rows, foreign, zero, current, tomorrow, far);
    }

    private InventoryTransaction history(ListItem row, User actor) {
        return InventoryTransaction.builder().inventoryBalance(em.getReference(InventoryBalance.class, row.id()))
                .type(InventoryTransactionType.ADJUSTMENT).availableDelta(3)
                .referenceType("EXPIRED_TEST").referenceId(row.id()).createdBy(actor).build();
    }

    private ListItem row(InventoryLot lot, Warehouse warehouse, String code, int available, int allocated, int quarantined) {
        var location = save(StorageLocation.builder().warehouse(warehouse).code(code)
                .capacity(100).storageType(StorageType.AMBIENT).build());
        var balance = save(InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build());
        jdbc.update("""
                update inventory_balance_tb set available_quantity=?, allocated_quantity=?, quarantined_quantity=?
                where id=?
                """, available, allocated, quarantined, balance.getId());
        return new ListItem(balance.getId(), lot.getProduct().getSku(), lot.getProduct().getName(),
                lot.getLotNumber(), lot.getExpirationDate(), warehouse.getName(), code, available, allocated,
                quarantined, (long) available + allocated + quarantined);
    }

    private Snapshot snapshot() {
        return new Snapshot(jdbc.queryForList("select * from inventory_balance_tb order by id"),
                jdbc.queryForList("select * from inventory_transaction_tb order by id"));
    }

    private Product product(Organization owner, String code, int imminent, int minimum) {
        var product = Product.builder().organization(owner).sku(code).name(code).storageType(StorageType.AMBIENT).build();
        product.changeImminentDays(imminent);
        product.changeMinShippableDays(minimum);
        return save(product);
    }

    private Warehouse warehouse(Organization owner, String code) {
        return save(Warehouse.builder().organization(owner).code(code).name(code).build());
    }

    private InventoryLot lot(Product product, String number, LocalDate expiry) {
        return save(new InventoryLot(product, number, expiry.minusDays(30), expiry));
    }

    private <T> T save(T entity) {
        em.persist(entity);
        return entity;
    }

    private LocalDate todayInSeoul() {
        return LocalDate.now(ZoneId.of("Asia/Seoul"));
    }

    private record Fixture(Long ownerId, Long otherId, Long emptyId, List<ListItem> expired,
                           ListItem foreign, ListItem zero, ListItem today, ListItem tomorrow, ListItem far) {}

    private record Snapshot(List<Map<String, Object>> balances, List<Map<String, Object>> history) {}
}
