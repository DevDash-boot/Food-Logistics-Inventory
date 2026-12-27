package com.foodlogistics.inventory.domain.inventoryBalance;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import java.time.LocalDate;
import static org.assertj.core.api.Assertions.assertThat;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.inventory.domain.inventoryBalance.dto.InventoryBalanceResponse.LocationItem;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "spring.jpa.properties.hibernate.generate_statistics=true",
        "spring.datasource.url=jdbc:h2:mem:lotDetail", "spring.flyway.enabled=false"})
class LotDetailTest {
    @Autowired EntityManager em;
    @Autowired InventoryBalanceService service;
    private static final LocalDate MADE = LocalDate.of(2030, 1, 1);

    private <T> T save(T value) {
        em.persist(value);
        return value;
    }

    private InventoryLot lot(Organization org, String sku, String number) {
        var product = save(Product.builder().organization(org).sku(sku).name("Food-" + sku)
                .storageType(StorageType.AMBIENT).build());
        return save(new InventoryLot(product, number, MADE, MADE.plusYears(1)));
    }

    private Warehouse warehouse(Organization org, String code, String name) {
        return save(Warehouse.builder().organization(org).code(code).name(name).build());
    }

    private LocationItem row(InventoryLot lot, Warehouse warehouse, String code, int qty) {
        var location = save(StorageLocation.builder().warehouse(warehouse).code(code)
                .capacity(Integer.MAX_VALUE).storageType(StorageType.AMBIENT).build());
        var balance = save(InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build());
        em.createQuery("update InventoryBalance b set b.availableQuantity=:q, b.allocatedQuantity=2, "
                + "b.quarantinedQuantity=3 where b.id=:id")
                .setParameter("q", qty).setParameter("id", balance.getId()).executeUpdate();
        return new LocationItem(balance.getId(), warehouse.getName(), code, qty, 2, 3, qty + 5L);
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 20})
    @Transactional
    void twoQueriesAndUnchangedBalances(int count) {
        var org = save(new Organization("Query"));
        var lot = lot(org, "Q", "QUERY");
        var expected = new java.util.ArrayList<LocationItem>();
        for (int i = count; i > 0; i--) {
            var wh = warehouse(org, "W%02d".formatted(i), "Name" + (100 - i));
            expected.addFirst(row(lot, wh, "L" + i, i));
        }
        em.flush();
        em.clear();
        var stats = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        long before = stats.getPrepareStatementCount();
        var result = service.getLotDetail(org.getId(), "QUERY");
        em.flush();
        assertThat(stats.getPrepareStatementCount() - before).isEqualTo(2);
        assertThat(result.locations()).containsExactlyElementsOf(expected);
        assertThat(result.totalQuantity()).isEqualTo(expected.stream().mapToLong(LocationItem::totalQuantity).sum());
        em.clear();
        for (var item : expected) {
            var stored = em.find(InventoryBalance.class, item.inventoryBalanceId());
            assertThat(LocationItem.from(stored)).isEqualTo(item);
        }
    }

    @Test
    @Transactional
    void longTotals() {
        var org = save(new Organization("Large"));
        var lot = lot(org, "BIG", "BIG");
        var wh = warehouse(org, "BIG", "Large");
        var second = row(lot, wh, "Z", Integer.MAX_VALUE);
        var first = row(lot, wh, "A", 10);
        em.flush();
        em.clear();
        var result = service.getLotDetail(org.getId(), "BIG");
        assertThat(result.locations()).containsExactly(first, second);
        assertThat(result.availableQuantity()).isEqualTo(2147483657L);
        assertThat(result.totalQuantity()).isEqualTo(2147483667L);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "LOT_COLLECTION", matches = ".+")
    void localPostman(@LocalServerPort int port, @Autowired TransactionTemplate tx,
                      @Autowired PasswordEncoder encoder) throws Exception {
        String password = java.util.UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        tx.executeWithoutResult(status -> {
            var a = save(new Organization("Alpha"));
            var b = save(new Organization("Beta"));
            save(new User(null, "lot-check", encoder.encode(password), "Tester", a, UserStatus.ACTIVE));
            var w2 = warehouse(a, "B", "Alpha");
            var w1 = warehouse(a, "A", "Zulu");
            var shared = lot(a, "S", "SHARED");
            row(shared, w2, "L0", 9);
            row(shared, w1, "L2", 7);
            row(shared, w1, "L1", 4);
            row(lot(b, "F", "SHARED"), warehouse(b, "C", "Other"), "L3", 99);
            row(lot(a, "ONE", "ONE"), w1, "L4", 11);
            lot(a, "E", "EMPTY");
            lot(a, "D1", "DUP");
            lot(a, "D2", "DUP");
            lot(b, "B", "FOREIGN");
        });
        var process = new ProcessBuilder("postman", "collection", "run", System.getenv("LOT_COLLECTION"),
                "--env-var", "port=" + port, "--env-var", "pwd=" + password,
                "--ignore-redirects", "--no-report-events").redirectErrorStream(true).start();
        try (var lines = process.inputReader().lines()) {
            lines.filter(s -> s.matches(".*(assertions|requests|PASS_|FAIL_|Error:|error:).*"))
                    .filter(s -> !s.contains(password) && !s.contains("Bearer"))
                    .forEach(System.out::println);
        }
        assertThat(process.waitFor()).isZero();
    }
}