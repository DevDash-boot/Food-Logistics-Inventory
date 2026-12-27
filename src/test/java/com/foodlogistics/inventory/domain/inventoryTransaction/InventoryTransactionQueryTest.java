package com.foodlogistics.inventory.domain.inventoryTransaction;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.*;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryTransaction.dto.InventoryTransactionResponse.ListItem;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "spring.jpa.properties.hibernate.generate_statistics=true",
        "spring.datasource.url=jdbc:h2:mem:transactionQuery", "spring.flyway.enabled=false"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class InventoryTransactionQueryTest {
    @Autowired EntityManager em;
    @Autowired InventoryTransactionService service;
    @Autowired TransactionTemplate tx;
    @Autowired RoleRepository roles;
    @Autowired PasswordEncoder encoder;
    @LocalServerPort int port;
    private final String password = UUID.randomUUID().toString().substring(0, 12);
    private final List<ListItem> expected = new ArrayList<>();
    private String encoded;
    private Long orgId, emptyId, foreignActorId;
    private static final LocalDateTime TIME = LocalDateTime.of(2026, 1, 1, 12, 0);

    private <T> T save(T value) {
        em.persist(value);
        return value;
    }

    private User user(Organization org, String key) {
        return save(new User(null, "tx-" + key, encoded, "Actor" + key, org, UserStatus.ACTIVE));
    }

    private ListItem fixture(int i, Organization productOrg, Organization warehouseOrg, User actor) {
        var product = save(Product.builder().organization(productOrg).sku("S" + i)
                .name("Product" + i).storageType(StorageType.AMBIENT).build());
        var lot = save(new InventoryLot(product, "LOT" + i, TIME.toLocalDate(), TIME.plusYears(1).toLocalDate()));
        var wh = save(Warehouse.builder().organization(warehouseOrg).code("W" + i).name("Warehouse" + i).build());
        var location = save(StorageLocation.builder().warehouse(wh).code("L" + i)
                .capacity(100).storageType(StorageType.AMBIENT).build());
        var balance = save(InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build());
        balance.increaseAvailable(i + 1);
        var type = InventoryTransactionType.values()[i % 12];
        int delta = i % 3 - 1;
        var row = save(InventoryTransaction.builder().inventoryBalance(balance).type(type)
                .availableDelta(delta).allocatedDelta(-2 * delta).quarantinedDelta(3 * delta)
                .referenceType("REF" + i).referenceId(100L + i).createdBy(actor).build());
        // The oldest ID is newest by time. The other 20 rows tie across the page boundary.
        var time = i == 0 ? TIME.plusDays(1) : TIME;
        em.flush();
        em.createNativeQuery("update inventory_transaction_tb set created_at=?1 where id=?2")
                .setParameter(1, time).setParameter(2, row.getId()).executeUpdate();
        return new ListItem(row.getId(), balance.getId(), "S" + i, "Product" + i, "LOT" + i,
                "Warehouse" + i, "L" + i, type, delta, -2 * delta, 3 * delta, "REF" + i, 100L + i,
                actor.getId(), actor.getName(), time);
    }

    @BeforeAll
    void seed() {
        encoded = encoder.encode(password);
        tx.executeWithoutResult(status -> {
            var a = save(new Organization("A"));
            var b = save(new Organization("B"));
            var probe = save(new Organization("Probe"));
            orgId = a.getId();
            emptyId = b.getId();
            user(a, "none");
            user(b, "empty");
            user(probe, "probe");
            for (var role : RoleCode.values()) {
                save(new UserRole(user(a, role.name()), roles.findByRoleCode(role)));
            }
            for (int i = 0; i <= 20; i++) {
                expected.add(fixture(i, a, a, user(a, String.valueOf(i))));
            }
            expected.subList(1, 21).sort(Comparator.comparing(ListItem::id).reversed());
            fixture(21, b, a, user(a, "mixedP"));
            fixture(22, a, b, user(a, "mixedW"));
            var foreign = user(b, "foreign");
            foreignActorId = foreign.getId();
            fixture(23, probe, probe, foreign);
        });
    }

    @Test
    void allFieldsTypesAndStablePages() {
        var first = service.getInventoryTransactions(orgId, 0);
        var last = service.getInventoryTransactions(orgId, 1);
        assertThat(first.totalElements()).isEqualTo(21);
        assertThat(first.totalPages()).isEqualTo(2);
        assertThat(first.size()).isEqualTo(20);
        assertThat(first.content()).containsExactlyElementsOf(expected.subList(0, 20));
        assertThat(last.content()).containsExactly(expected.getLast());
        assertThat(last.totalElements()).isEqualTo(21);
        assertThat(InventoryTransactionType.values()).hasSize(12);
        assertThat(first.content()).extracting(ListItem::type).contains(InventoryTransactionType.values());
        assertThat(service.getInventoryTransactions(orgId, 2).content()).isEmpty();
        assertThat(service.getInventoryTransactions(emptyId, 0).totalElements()).isZero();
    }

    @Test
    void foreignActorExcludedFromRowsAndForcedCount() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var probe = em.find(InventoryTransaction.class, em.createQuery(
                    "select t.id from InventoryTransaction t where t.createdBy.id = :actor", Long.class)
                    .setParameter("actor", foreignActorId).getSingleResult())
                    .getInventoryBalance().getInventoryLot().getProduct().getOrganization();
            var empty = service.getInventoryTransactions(probe.getId(), 0);
            assertThat(empty.content()).isEmpty();
            assertThat(empty.totalElements()).isZero();
            assertThat(empty.totalPages()).isZero();

            // A full page forces the count query. Including the foreign actor would yield 21 / 2.
            var valid = new ArrayList<Long>();
            for (int i = 24; i < 44; i++) {
                valid.add(fixture(i, probe, probe, user(probe, "valid" + i)).id());
            }
            em.flush();
            em.clear();
            var stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
            long start = stats.getPrepareStatementCount();
            var page = service.getInventoryTransactions(probe.getId(), 0);
            assertThat(stats.getPrepareStatementCount() - start).isEqualTo(2);
            assertThat(page.content()).extracting(ListItem::id).containsExactlyElementsOf(valid.reversed());
            assertThat(page.totalElements()).isEqualTo(20);
            assertThat(page.totalPages()).isEqualTo(1);
            assertThat(service.getInventoryTransactions(probe.getId(), 1).content()).isEmpty();
        });
    }

    @Test
    void fullPageUsesTwoStatements() {
        tx.executeWithoutResult(status -> {
            em.flush();
            em.clear();
            var stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
            long start = stats.getPrepareStatementCount();
            var page = service.getInventoryTransactions(orgId, 0);
            assertThat(stats.getPrepareStatementCount() - start).isEqualTo(2);
            assertThat(page.content()).containsExactlyElementsOf(expected.subList(0, 20));
            assertThat(page.totalElements()).isEqualTo(21);
        });
    }

    private List<?> snapshot() {
        return tx.execute(status -> List.of(
                em.createNativeQuery("select * from inventory_balance_tb order by id").getResultList(),
                em.createNativeQuery("select * from inventory_transaction_tb order by id").getResultList()));
    }

    @Test
    void readDoesNotChangeStoredRows() {
        var before = snapshot();
        service.getInventoryTransactions(orgId, 0);
        service.getInventoryTransactions(orgId, 1);
        assertThat(snapshot()).usingRecursiveComparison().isEqualTo(before);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "TX_COLLECTION", matches = ".+")
    void postman() throws Exception {
        var before = snapshot();
        var process = new ProcessBuilder("postman", "collection", "run", System.getenv("TX_COLLECTION"),
                "--env-var", "port=" + port, "--env-var", "pwd=" + password,
                "--env-var", "actor=" + foreignActorId, "--env-var", "balance=" + expected.getFirst().inventoryBalanceId(),
                "--ignore-redirects", "--no-report-events").redirectErrorStream(true).start();
        try (var lines = process.inputReader().lines()) {
            lines.map(String::strip).filter(s -> s.matches("(Pass|Fail) +TX_[A-Za-z0-9_]+")
                    || s.matches("[|] +(requests|assertions) +[|] +[0-9]+ +[|] +[0-9]+ +[|]"))
                    .forEach(System.out::println);
        }
        assertThat(process.waitFor(30, TimeUnit.SECONDS)).isTrue();
        assertThat(snapshot()).usingRecursiveComparison().isEqualTo(before);
        assertThat(process.exitValue()).isZero();
    }
}
