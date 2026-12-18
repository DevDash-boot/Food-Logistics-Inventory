package com.foodlogistics.inventory.domain.inventoryBalance;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.inventory.domain.inventoryBalance.dto.InventoryBalanceResponse.ListItem;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "spring.jpa.properties.hibernate.generate_statistics=true"
})
class ExpiringInventoryTest {
    @Autowired EntityManager em;
    @Autowired InventoryBalanceService service;
    @Autowired InventoryBalanceRepository repository;
    @Autowired TransactionTemplate transaction;
    @Autowired PasswordEncoder encoder;
    @LocalServerPort int port;

    @Test
    @Transactional
    void seoulTodayAndProductSpecificBoundsFollowPolicyUpdates() {
        var today = todayInSeoul();
        var org = save(new Organization("Expiry boundary"));
        var warehouse = warehouse(org, "MAIN");
        var standard = product(org, "DEFAULT");
        assertThat(standard.getImminentDays()).isEqualTo(7);
        standard.changeMinShippableDays(30);
        var sameDay = product(org, "ZERO");
        sameDay.changeImminentDays(0);

        var expected = new ArrayList<Long>();
        for (int offset : new int[]{-1, 0, 1, 6, 7, 8}) {
            var row = row(lot(standard, "D" + offset, today.plusDays(offset)), warehouse, "D" + offset, 1, 0, 0);
            if (offset >= 0 && offset <= 7) {
                expected.add(row.id());
            }
        }
        var zeroToday = row(lot(sameDay, "Z0", today), warehouse, "Z0", 1, 0, 0);
        var zeroLater = row(lot(sameDay, "Z1", today.plusDays(1)), warehouse, "Z1", 1, 0, 0);
        row(lot(sameDay, "Z-1", today.minusDays(1)), warehouse, "Z-1", 1, 0, 0);
        expected.add(1, zeroToday.id());
        flushAndClear();

        assertThat(service.getExpiringInventory(org.getId(), 0).content())
                .extracting(ListItem::id).containsExactlyElementsOf(expected);
        var updated = em.find(Product.class, sameDay.getId());
        updated.changeImminentDays(1);
        flushAndClear();
        expected.add(3, zeroLater.id());
        assertThat(service.getExpiringInventory(org.getId(), 0).content())
                .extracting(ListItem::id).containsExactlyElementsOf(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2028-02-28", "2026-12-31"})
    @Transactional
    void repositoryAddsDaysAcrossMonthAndYear(String date) {
        var today = LocalDate.parse(date);
        var org = save(new Organization("Expiry calendar"));
        var warehouse = warehouse(org, "CAL");
        var product = product(org, "CAL");
        product.changeImminentDays(2);
        var edge = row(lot(product, "EDGE", today.plusDays(2)), warehouse, "EDGE", 1, 0, 0);
        row(lot(product, "AFTER", today.plusDays(3)), warehouse, "AFTER", 1, 0, 0);
        row(lot(product, "BEFORE", today.minusDays(1)), warehouse, "BEFORE", 1, 0, 0);
        flushAndClear();

        assertThat(repository.findExpiringInventory(org.getId(), today, PageRequest.of(0, 20)).getContent())
                .extracting(InventoryBalance::getId).containsExactly(edge.id());
    }

    @Test
    @Transactional
    void pagesPreserveQuantitiesAndFilterBothOrganizationsWithTwoStatements() {
        Fixture fixture = fixture(todayInSeoul());
        flushAndClear();
        var before = snapshot();
        var stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        long statements = stats.getPrepareStatementCount();
        var first = service.getExpiringInventory(fixture.owner().getId(), 0);
        em.flush();
        assertThat(stats.getPrepareStatementCount() - statements).isEqualTo(2);
        assertThat(first.content()).containsExactlyElementsOf(fixture.expected().subList(0, 20));
        assertThat(first.page()).isZero();
        assertThat(first.size()).isEqualTo(20);
        assertThat(first.totalElements()).isEqualTo(21);
        assertThat(first.totalPages()).isEqualTo(2);

        var second = service.getExpiringInventory(fixture.owner().getId(), 1);
        assertThat(second.page()).isEqualTo(1);
        assertThat(second.content()).containsExactly(fixture.expected().getLast());
        assertThat(second.totalElements()).isEqualTo(21);
        assertThat(second.totalPages()).isEqualTo(2);
        assertThat(service.getExpiringInventory(fixture.owner().getId(), 2).content()).isEmpty();
        assertThat(service.getExpiringInventory(fixture.other().getId(), 0).content()).containsExactly(fixture.foreign());
        flushAndClear();
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "EXPIRING_COLLECTION", matches = ".+")
    void postmanVerifiesRealHttpAndLeavesFixturesUnchanged() throws Exception {
        String password = UUID.randomUUID().toString().replace("-", "");
        LocalDate today = todayInSeoul();
        var fixture = transaction.execute(status -> {
            var data = fixture(today);
            String hash = encoder.encode(password);
            save(new User(null, "expiry-a", hash, "Tester", data.owner(), UserStatus.ACTIVE));
            save(new User(null, "expiry-b", hash, "Tester", data.other(), UserStatus.ACTIVE));
            return data;
        });

        var before = transaction.execute(status -> snapshot());
        var results = new ArrayList<String>();
        var process = new ProcessBuilder("postman", "collection", "run", System.getenv("EXPIRING_COLLECTION"),
                "--env-var", "port=" + port, "--env-var", "pwd=" + password,
                "--env-var", "today=" + today, "--env-var", "firstId=" + fixture.expected().getFirst().id(),
                "--env-var", "lastId=" + fixture.expected().getLast().id(),
                "--env-var", "foreignId=" + fixture.foreign().id(), "--ignore-redirects", "--no-report-events",
                "--timeout-request", "10000", "--timeout", "45000", "--disable-unicode")
                .redirectErrorStream(true).start();
        try {
            try (var lines = process.inputReader().lines()) {
                lines.map(String::strip)
                        .filter(line -> line.matches(".*EXP_[A-Z0-9_]+")
                                || line.matches("[|] +(requests|assertions) +[|] +[0-9]+ +[|] +[0-9]+ +[|]"))
                        .forEach(results::add);
            }
            assertThat(process.waitFor(55, TimeUnit.SECONDS)).isTrue();
            results.forEach(System.out::println);
            assertThat(process.exitValue()).as("Postman CLI exit code").isZero();
            assertThat(results).anyMatch(line -> line.matches(".*[|] +assertions +[|] +[1-9][0-9]* +[|] +0 +[|]"));
            var after = transaction.execute(status -> snapshot());
            assertThat(after).isEqualTo(before);
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private Fixture fixture(LocalDate today) {
        var owner = save(new Organization("Expiry A"));
        var other = save(new Organization("Expiry B"));
        var main = warehouse(owner, "MAIN");
        var external = warehouse(other, "EXT");
        var shared = lot(product(owner, "SHARED"), "SHARED", today);
        var expected = new ArrayList<ListItem>();
        expected.add(row(shared, main, "ALLOCATED", 0, 4, 0));
        expected.add(row(shared, main, "QUARANTINED", 0, 0, 5));
        expected.add(row(shared, main, "MIXED", 2, 3, 4));
        row(shared, main, "ZERO", 0, 0, 0);
        for (int i = 0; i < 18; i++) {
            String key = "ROW" + i;
            var warehouse = warehouse(owner, key);
            var lot = lot(product(owner, key), key, today.plusDays(i % 3 + 1));
            expected.add(row(lot, warehouse, key, 1, 0, 0));
        }
        expected.sort(Comparator.comparing(ListItem::expirationDate).thenComparing(ListItem::id));
        var foreignLot = lot(product(other, "FOREIGN"), "FOREIGN", today);
        var foreign = row(foreignLot, external, "FOREIGN", 8, 0, 0);
        row(shared, external, "WRONGWAREHOUSE", 8, 0, 0);
        row(foreignLot, main, "WRONGPRODUCT", 8, 0, 0);
        row(lot(product(owner, "EXPIRED"), "EXPIRED", today.minusDays(1)), main, "EXPIRED", 8, 0, 0);
        var narrow = product(owner, "NARROW");
        narrow.changeImminentDays(0);
        row(lot(narrow, "NARROW", today.plusDays(1)), main, "NARROW", 8, 0, 0);
        return new Fixture(owner, other, expected, foreign);
    }

    private List<BalanceState> snapshot() {
        return em.createQuery("select b from InventoryBalance b order by b.id", InventoryBalance.class)
                .getResultList().stream().map(b -> new BalanceState(b.getId(), b.getInventoryLot().getId(),
                        b.getStorageLocation().getId(), b.getAvailableQuantity(), b.getAllocatedQuantity(),
                        b.getQuarantinedQuantity(), b.getVersion())).toList();
    }

    private <T> T save(T entity) {
        em.persist(entity);
        return entity;
    }

    private Product product(Organization org, String code) {
        return save(Product.builder().organization(org).sku(code).name(code)
                .storageType(StorageType.AMBIENT).build());
    }

    private Warehouse warehouse(Organization org, String code) {
        return save(Warehouse.builder().organization(org).code(code).name(code).build());
    }

    private InventoryLot lot(Product product, String number, LocalDate expiry) {
        return save(new InventoryLot(product, number, expiry.minusDays(30), expiry));
    }

    private ListItem row(InventoryLot lot, Warehouse warehouse, String code, int available, int allocated, int quarantined) {
        var location = save(StorageLocation.builder().warehouse(warehouse).code(code)
                .capacity(100).storageType(StorageType.AMBIENT).build());
        var balance = save(InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build());
        em.createQuery("""
                update InventoryBalance b set b.availableQuantity=:available, b.allocatedQuantity=:allocated,
                    b.quarantinedQuantity=:quarantined where b.id=:id
                """).setParameter("available", available).setParameter("allocated", allocated)
                .setParameter("quarantined", quarantined).setParameter("id", balance.getId()).executeUpdate();
        return new ListItem(balance.getId(), lot.getProduct().getSku(), lot.getProduct().getName(), lot.getLotNumber(),
                lot.getExpirationDate(), warehouse.getName(), code, available, allocated, quarantined,
                (long) available + allocated + quarantined);
    }

    private void flushAndClear() {
        em.flush();
        em.clear();
    }

    private LocalDate todayInSeoul() {
        return LocalDate.now(ZoneId.of("Asia/Seoul"));
    }

    private record Fixture(Organization owner, Organization other, List<ListItem> expected, ListItem foreign) {}

    private record BalanceState(Long id, Long lotId, Long locationId, int available, int allocated,
                                int quarantined, Long version) {}
}
