package com.foodlogistics.inventory.domain.stocktake;

import com.foodlogistics.inventory.Issue161MysqlRace;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.RoleCode;
import com.foodlogistics.account.user.RoleRepository;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRole;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.inventoryAdjustment.AdjustmentReasonType;
import com.foodlogistics.inventory.domain.inventoryAdjustment.InventoryAdjustment;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransaction;
import com.foodlogistics.inventory.domain.category.ProductCategory;
import com.foodlogistics.inventory.domain.category.ProductCategoryGroup;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.supplier.Supplier;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.subscription.billing.BillingKey;
import com.foodlogistics.subscription.billing.Subscription;
import com.foodlogistics.subscription.plan.SubscriptionPlan;
import com.foodlogistics.returnquality.returnorder.ReturnSubscriptionFixture;
import jakarta.persistence.EntityManager;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "spring.datasource.url=jdbc:h2:mem:stocktakeRegistration",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.open-in-view=false",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector="
                + "com.foodlogistics.inventory.domain.stocktake.StocktakeRegistrationTest$SqlTrace"
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class StocktakeRegistrationTest {
    private static final String PATH = "/api/stocktakes";
    private static final String WAREHOUSE_NAME = "Stocktake warehouse";
    private static final long MISSING = Long.MAX_VALUE;

    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired RoleRepository roleRepository;
    @Autowired StocktakeRepository stocktakes;
    @Autowired StocktakeLineRepository lines;
    @Autowired ObjectMapper json;
    @Autowired MockMvc mvc;
    @LocalServerPort int port;

    private final Map<RoleCode, String> logins = new EnumMap<>(RoleCode.class);
    private Fixture fixture;
    private String password;
    private String authorization;
    private ReadFixture readFixture;

    @DynamicPropertySource
    static void useIsolatedMysqlWhenRequested(DynamicPropertyRegistry registry) {
        String port = System.getenv("STOCKTAKE_MYSQL_TEST_PORT");
        if (port == null) {
            return;
        }
        if (!port.matches("[1-9][0-9]{4}") || Integer.parseInt(port) <= 33060
                || Integer.parseInt(port) > 65535) {
            throw new IllegalArgumentException("Use the dedicated high port of the isolated MySQL fixture");
        }
        registry.add("spring.datasource.url", () -> "jdbc:mysql://127.0.0.1:" + port
                + "/wms_issue7_test?allowPublicKeyRetrieval=true&sslMode=DISABLED");
        registry.add("spring.datasource.username", () -> "root");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }

    private static boolean mysql() {
        return System.getenv("STOCKTAKE_MYSQL_TEST_PORT") != null;
    }

    @BeforeAll
    void prepareIsolatedFixture() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        password = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        String encoded = encoder.encode(password);
        fixture = tx.execute(status -> {
            var org = persist(new Organization("Stocktake " + suffix));
            var foreign = persist(new Organization("Foreign stocktake " + suffix));
            for (var role : RoleCode.values()) {
                String login = "st-" + role.ordinal() + "-" + suffix;
                var user = persist(new User(null, login, encoded, "Stocktake fixture", org, UserStatus.ACTIVE));
                persist(new UserRole(user, roleRepository.findByRoleCode(role)));
                logins.put(role, login);
            }

            subscribe(org, "ST-" + suffix);

            var main = warehouse(org, "MAIN", WAREHOUSE_NAME, InventoryStatus.ACTIVE);
            var other = warehouse(org, "OTHER", "Other warehouse", InventoryStatus.ACTIVE);
            var deleted = warehouse(org, "DELETED", "Deleted warehouse", InventoryStatus.DELETED);
            var inactive = warehouse(org, "INACTIVE", "Inactive warehouse", InventoryStatus.INACTIVE);
            var external = warehouse(foreign, "MAIN", "Foreign warehouse", InventoryStatus.ACTIVE);
            var first = location(main, "A", 150);
            var second = location(main, "B", 150);
            var ids = new ArrayList<Long>();
            for (int index = 0; index < 20; index++) {
                ids.add(balance(org, "LOT-" + index, (index % 2 == 0) ? first : second, 10, 3, 2, index + 7));
            }
            var remote = balance(org, "OTHER", location(other, "A", 15), 10, 3, 2, 41);
            var foreignBalance = balance(foreign, "FOREIGN", location(external, "A", 15), 10, 3, 2, 42);
            var max = balance(org, "MAX", location(main, "LIMIT", Integer.MAX_VALUE),
                    Integer.MAX_VALUE - 2, 1, 1, 43);
            var overflow = balance(org, "OVERFLOW", location(main, "OVERFLOW", Integer.MAX_VALUE),
                    Integer.MAX_VALUE, 1, 0, 44);
            return new Fixture(org.getId(), foreign.getId(), main.getId(), external.getId(), deleted.getId(),
                    inactive.getId(), List.copyOf(ids), remote, foreignBalance, max, overflow);
        });
        authorization = login(RoleCode.ORG_ADMIN);
    }

    @ParameterizedTest
    @EnumSource(RegistrationSize.class)
    void createsHeaderAndLinesWithoutMutatingStock(RegistrationSize size) throws Exception {
        var selected = fixture.balances.subList(0, size.count);
        var before = snapshot();
        var counts = counts();
        var started = LocalDateTime.now(ZoneId.of("Asia/Seoul"));
        var response = submit(authorization, request(fixture.warehouse, selected));
        var finished = LocalDateTime.now(ZoneId.of("Asia/Seoul"));
        assertThat(response.status).isEqualTo(201);
        var data = response.body.get("data");
        assertThat(data.get("warehouseId").asLong()).isEqualTo(fixture.warehouse);
        assertThat(data.get("warehouseName").asString()).isEqualTo(WAREHOUSE_NAME);
        assertThat(data.get("status").asString()).isEqualTo("IN_PROGRESS");
        var startedAt = LocalDateTime.parse(data.get("startedAt").asString());
        // The API timestamp identifies a microsecond that intersects the request window.
        assertThat(startedAt).isBeforeOrEqualTo(finished);
        assertThat(startedAt.plusNanos(999)).isAfterOrEqualTo(started);

        long stocktakeId = data.get("id").asLong();
        var header = stocktakes.findByIdAndOrganizationId(stocktakeId, fixture.org).orElseThrow();
        assertThat(header.getWarehouse().getId()).isEqualTo(fixture.warehouse);
        assertThat(header.getStatus()).isEqualTo(StocktakeStatus.IN_PROGRESS);
        assertThat(header.getCompletedAt()).isNull();
        assertThat(startedAt).isEqualTo(header.getStartedAt());
        assertThat(stocktakes.findByIdAndOrganizationId(stocktakeId, fixture.foreignOrg)).isEmpty();

        var saved = lines.findAllByStocktakeIdAndOrganizationId(stocktakeId, fixture.org);
        assertThat(saved).extracting(line -> line.getInventoryBalance().getId()).containsExactlyElementsOf(selected);
        assertThat(lines.findAllByStocktakeIdAndOrganizationId(stocktakeId, fixture.foreignOrg)).isEmpty();
        for (var line : saved) {
            var balance = line.getInventoryBalance();
            assertThat(line.getSystemQuantity()).isEqualTo(15);
            assertThat(line.getCountedQuantity()).isNull();
            assertThat(line.getAdjustedQuantity()).isZero();
            assertThat(line.getBalanceVersion()).isEqualTo(balance.getVersion()).isPositive();
            assertThat(line.getExpectedBalanceVersion()).isEqualTo(line.getBalanceVersion());
        }
        assertThat(counts()).isEqualTo(counts.plus(1, size.count));
        assertThat(snapshot()).isEqualTo(before);
    }

    @ParameterizedTest
    @EnumSource(Rejection.class)
    void rejectedRequestsLeaveAllRowsUnchanged(Rejection scenario) throws Exception {
        long valid = fixture.balances.getFirst();
        long warehouse = fixture.warehouse;
        String body = switch (scenario) {
            case WAREHOUSE_MISSING -> json.writeValueAsString(Map.of("inventoryBalanceIds", List.of(valid)));
            case WAREHOUSE_NEGATIVE -> request(-1, List.of(valid));
            case WAREHOUSE_ZERO -> request(0, List.of(valid));
            case BALANCES_MISSING -> json.writeValueAsString(Map.of("warehouseId", warehouse));
            case BALANCES_EMPTY -> request(warehouse, List.of());
            case BALANCE_NULL -> request(warehouse, Arrays.asList(valid, null));
            case BALANCE_NEGATIVE -> request(warehouse, List.of(-1L));
            case BALANCE_ZERO -> request(warehouse, List.of(0L));
            case DUPLICATE -> request(warehouse, List.of(valid, valid));
            case WAREHOUSE_UNKNOWN -> request(MISSING, List.of(valid));
            case BALANCE_UNKNOWN -> request(warehouse, List.of(MISSING));
            case WAREHOUSE_DELETED -> request(fixture.deletedWarehouse, List.of(valid));
            case WAREHOUSE_INACTIVE -> request(fixture.inactiveWarehouse, List.of(valid));
            case FOREIGN_WAREHOUSE -> request(fixture.foreignWarehouse, List.of(fixture.foreignBalance));
            case FOREIGN_BALANCE -> request(warehouse, List.of(fixture.foreignBalance));
            case OTHER_WAREHOUSE_BALANCE -> request(warehouse, List.of(fixture.otherBalance));
            case MIXED_MISSING -> request(warehouse, List.of(valid, MISSING));
            case MIXED_FOREIGN -> request(warehouse, List.of(valid, fixture.foreignBalance));
            case MIXED_WAREHOUSE -> request(warehouse, List.of(valid, fixture.otherBalance));
            case GUEST -> request(warehouse, List.of(valid));
        };
        var before = snapshot();
        var counts = counts();
        var prior = stocktakeRows();
        var response = submit(scenario == Rejection.GUEST ? null : authorization, body);
        assertThat(response.status).as(scenario.name()).isEqualTo(scenario.status);
        assertThat(response.body.get("code").asString()).as(scenario.name()).isEqualTo(scenario.code);
        assertThat(counts()).isEqualTo(counts);
        assertThat(stocktakeRows()).isEqualTo(prior);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void detailInsertFailureRollsBackHeaderAndPrecedingDetail() throws Exception {
        var selected = fixture.balances.subList(0, 2);
        if (mysql()) {
            jdbc.execute("""
                    create trigger stocktake_test_failure before insert on stocktake_line_tb for each row
                    begin
                        if new.inventory_balance_id = %d then
                            signal sqlstate '23000' set message_text = 'Isolated test detail insert failure';
                        end if;
                    end
                    """.formatted(selected.getLast()));
        } else {
            jdbc.execute("alter table stocktake_line_tb add constraint ck_stocktake_test_failure "
                    + "check (inventory_balance_id <> " + selected.getLast() + ") nocheck");
        }
        try {
            var before = snapshot();
            var counts = counts();
            var result = trace(() -> submit(authorization, request(fixture.warehouse, selected)));
            assertThat(result.response.status).isEqualTo(409);
            assertThat(result.response.body.get("code").asString()).isEqualTo("CONFLICT");
            assertThat(result.sql.insertsInto("stocktake_tb")).isEqualTo(1);
            assertThat(result.sql.insertsInto("stocktake_line_tb")).isEqualTo(2);
            assertThat(counts()).isEqualTo(counts);
            assertThat(snapshot()).isEqualTo(before);
            System.out.println("STOCKTAKE_ROLLBACK http=" + result.response.status
                    + " code=" + result.response.body.get("code").asString() + " header_attempt=1 line_attempt=2");
        } finally {
            jdbc.execute(mysql() ? "drop trigger stocktake_test_failure"
                    : "alter table stocktake_line_tb drop constraint ck_stocktake_test_failure");
        }
    }

    @ParameterizedTest
    @EnumSource(value = RoleCode.class, names = {
            "INVENTORY_STAFF", "ORG_ADMIN", "INBOUND_STAFF", "OUTBOUND_STAFF", "QUALITY_STAFF"
    })
    void registrationRequiresInventoryRoleOrOrganizationAdmin(RoleCode role) throws Exception {
        var token = login(role);
        var before = snapshot();
        var counts = counts();
        var prior = stocktakeRows();
        var result = submit(token, request(fixture.warehouse, List.of(fixture.balances.getFirst())));
        if (role == RoleCode.INVENTORY_STAFF || role == RoleCode.ORG_ADMIN) {
            assertThat(result.status).isEqualTo(201);
            assertThat(lines.findAllByStocktakeIdAndOrganizationId(result.id(), fixture.org)).hasSize(1);
            assertThat(counts()).isEqualTo(counts.plus(1, 1));
        } else {
            assertThat(result.status).isEqualTo(403);
            assertThat(result.body.get("code").asString()).isEqualTo("FORBIDDEN");
            assertThat(stocktakeRows()).isEqualTo(prior);
        }
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void enforcesCompositeUniqueOnlyWithinTheSameStocktake() throws Exception {
        long balance = fixture.balances.getFirst();
        var first = submit(authorization, request(fixture.warehouse, List.of(balance)));
        var second = submit(authorization, request(fixture.warehouse, List.of(balance)));
        assertThat(first.status).isEqualTo(201);
        assertThat(second.status).isEqualTo(201);
        assertThat(second.id()).isNotEqualTo(first.id());
        var before = counts();
        assertThatThrownBy(() -> jdbc.update("""
                insert into stocktake_line_tb
                  (stocktake_id, inventory_balance_id, system_quantity, counted_quantity,
                   adjusted_quantity, balance_version, expected_balance_version)
                select stocktake_id, inventory_balance_id, system_quantity, counted_quantity,
                       adjusted_quantity, balance_version, expected_balance_version
                from stocktake_line_tb where stocktake_id = ? and inventory_balance_id = ?
                """, first.id(), balance))
                .isInstanceOf(DuplicateKeyException.class)
                .hasRootCauseInstanceOf(SQLException.class)
                .rootCause().satisfies(cause -> {
                    assertThat(cause.getMessage().toLowerCase(Locale.ROOT))
                            .contains("uk_stocktake_line_stocktake_balance");
                    assertThat(((SQLException) cause).getSQLState()).isEqualTo(mysql() ? "23000" : "23505");
                    if (mysql()) {
                        assertThat(((SQLException) cause).getErrorCode()).isEqualTo(1062);
                    }
                });
        assertThat(counts()).isEqualTo(before);
        assertThat(lines.findAllByStocktakeIdAndOrganizationId(first.id(), fixture.org)).hasSize(1);
        assertThat(lines.findAllByStocktakeIdAndOrganizationId(second.id(), fixture.org)).hasSize(1);
    }

    @Test
    void rejectsOverflowWithoutPersistingHeaderOrWrappedQuantity() throws Exception {
        var boundary = submit(authorization, request(fixture.warehouse, List.of(fixture.maxBalance)));
        assertThat(boundary.status).isEqualTo(201);
        assertThat(lines.findAllByStocktakeIdAndOrganizationId(boundary.id(), fixture.org))
                .singleElement().extracting(StocktakeLine::getSystemQuantity).isEqualTo(Integer.MAX_VALUE);
        var before = snapshot();
        var counts = counts();
        var prior = stocktakeRows();
        var overflow = submit(authorization, request(fixture.warehouse, List.of(fixture.overflowBalance)));
        assertThat(overflow.status).isEqualTo(409);
        assertThat(overflow.body.get("code").asString()).isEqualTo("INVALID_STATE");
        assertThat(stocktakeRows()).isEqualTo(prior);
        assertThat(snapshot()).isEqualTo(before);
        var result = trace(() -> submit(authorization,
                request(fixture.warehouse, List.of(fixture.balances.getFirst(), fixture.overflowBalance))));
        assertThat(result.response.status).isEqualTo(409);
        assertThat(result.response.body.get("code").asString()).isEqualTo("INVALID_STATE");
        assertThat(result.sql.insertsInto("stocktake_tb")).isEqualTo(1);
        assertThat(result.sql.insertsInto("stocktake_line_tb")).isZero();
        assertThat(counts()).isEqualTo(counts);
        assertThat(stocktakeRows()).isEqualTo(prior);
        assertThat(snapshot()).isEqualTo(before);
        System.out.println("STOCKTAKE_OVERFLOW http=" + result.response.status
                + " code=" + result.response.body.get("code").asString());
    }

    @Test
    void usesOneBalanceSelectForEitherOneOrTwentyLines() throws Exception {
        var single = trace(() -> submit(authorization, request(fixture.warehouse, fixture.balances.subList(0, 1))));
        var twenty = trace(() -> submit(authorization, request(fixture.warehouse, fixture.balances)));
        assertThat(single.response.status).isEqualTo(201);
        assertThat(twenty.response.status).isEqualTo(201);
        for (var sample : List.of(single, twenty)) {
            // 구독 접근 검사에 필요한 조회를 제외하고 업무 조회 횟수를 검증한다.
            var businessSelects = sample.sql.selects().stream()
                    .filter(sql -> !sql.contains(" from subscription_tb ")
                            && !sql.contains(" from payment_tb "))
                    .toList();

            assertThat(businessSelects).hasSize(2);
            assertThat(sample.sql.selectsFrom("inventory_balance_tb")).isEqualTo(1);
            assertThat(sample.sql.selectsFrom("warehouse")).isEqualTo(1);
            assertThat(sample.sql.insertsInto("stocktake_tb")).isEqualTo(1);
        }
        assertThat(single.sql.insertsInto("stocktake_line_tb")).isEqualTo(1);
        assertThat(twenty.sql.insertsInto("stocktake_line_tb")).isEqualTo(20);
        for (var sample : List.of(single, twenty)) {
            System.out.println("STOCKTAKE_SQL lines=" + sample.sql.insertsInto("stocktake_line_tb")
                    + " selects=" + sample.sql.selects().size()
                    + " balance=" + sample.sql.selectsFrom("inventory_balance_tb")
                    + " warehouse=" + sample.sql.selectsFrom("warehouse")
                    + " subscription=" + sample.sql.selectsFrom("subscription_tb")
                    + " inserts=" + sample.sql.statements.stream().filter(sql -> sql.startsWith("insert ")).count()
                    + " updates=" + sample.sql.statements.stream().filter(sql -> sql.startsWith("update ")).count());
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STOCKTAKE_MYSQL_TEST_PORT", matches = ".+")
    void verifiesMysqlForeignKeysChecksDefaultsAndEnumRoundTrips() throws Exception {
        var result = submit(authorization, request(fixture.warehouse, List.of(fixture.balances.getFirst())));
        assertThat(result.status).isEqualTo(201);
        long stocktakeId = result.id();
        long lineId = lines.findAllByStocktakeIdAndOrganizationId(stocktakeId, fixture.org).getFirst().getId();
        long approver = jdbc.queryForObject("select id from user_tb where login_id = ?",
                Long.class, logins.get(RoleCode.ORG_ADMIN));
        String newHeader = """
                insert into stocktake_tb (organization_id, warehouse_id, status, started_at)
                values (?, ?, 'IN_PROGRESS', now(6))
                """;
        String newLine = """
                insert into stocktake_line_tb
                  (stocktake_id, inventory_balance_id, system_quantity, balance_version, expected_balance_version)
                values (?, ?, ?, 7, 7)
                """;
        String newAdjustment = """
                insert into inventory_adjustment_tb (stocktake_line_id, quantity_delta, reason_type, reason, approver_id, request_id)
                values (?, ?, 'DAMAGE', 'fixture', ?, ?)
                """;

        var prior = stocktakeRows();
        assertMysqlError(1452, newHeader, MISSING, fixture.warehouse);
        assertMysqlError(1452, newHeader, fixture.org, MISSING);
        assertMysqlError(1452, newLine, MISSING, fixture.balances.getFirst(), 15);
        assertMysqlError(1452, newLine, stocktakeId, MISSING, 15);
        String requestId = UUID.randomUUID().toString();
        assertMysqlError(1452, newAdjustment, MISSING, 1, approver, requestId);
        assertMysqlError(1452, newAdjustment, lineId, 1, MISSING, requestId);
        assertMysqlError(3819, "update stocktake_line_tb set system_quantity=-1 where id=?", lineId);
        assertMysqlError(3819, "update stocktake_line_tb set counted_quantity=-1 where id=?", lineId);
        assertMysqlError(3819, newAdjustment, lineId, 0, approver, requestId);
        assertMysqlError(1048, newAdjustment, lineId, 1, approver, null);
        assertThat(stocktakeRows()).isEqualTo(prior);

        jdbc.update(newLine, stocktakeId, fixture.balances.get(1), 15);
        var defaultLine = lines.findAllByStocktakeIdAndOrganizationId(stocktakeId, fixture.org).getLast();
        assertThat(defaultLine.getCountedQuantity()).isNull();
        assertThat(defaultLine.getAdjustedQuantity()).isZero();
        for (var status : StocktakeStatus.values()) {
            jdbc.update("update stocktake_tb set status=? where id=?", status.name(), stocktakeId);
            assertThat(stocktakes.findByIdAndOrganizationId(stocktakeId, fixture.org).orElseThrow().getStatus())
                    .isEqualTo(status);
        }
        for (var reason : AdjustmentReasonType.values()) {
            long id = tx.execute(status -> persist(InventoryAdjustment.builder()
                    .stocktakeLine(em.getReference(StocktakeLine.class, lineId))
                    .approver(em.getReference(User.class, approver))
                    .quantityDelta(reason == AdjustmentReasonType.DAMAGE ? -1 : 1)
                    .reasonType(reason).reason("fixture").requestId(UUID.randomUUID().toString()).build()).getId());
            assertThat(jdbc.queryForObject("select reason_type from inventory_adjustment_tb where id=?",
                    String.class, id)).isEqualTo(reason.name());
            var stored = tx.execute(status -> em.find(InventoryAdjustment.class, id).getReasonType());
            assertThat(stored).isEqualTo(reason);
        }
        assertThat(jdbc.queryForObject("select count(*) from inventory_adjustment_tb where stocktake_line_id=?",
                Integer.class, lineId)).isEqualTo(AdjustmentReasonType.values().length);
        jdbc.update(newAdjustment, lineId, 1, approver, requestId);
        assertMysqlError(1062, newAdjustment, lineId, 2, approver, requestId);
        System.out.println("STOCKTAKE_MYSQL checks=3 foreign_keys=6 nullable=1 default_zero=1 status_enums=3 adjustment_enums=6");
    }

    private void assertMysqlError(int expected, String sql, Object... args) {
        assertThatThrownBy(() -> jdbc.update(sql, args))
                .hasRootCauseInstanceOf(SQLException.class)
                .rootCause().satisfies(cause -> assertThat(((SQLException) cause).getErrorCode()).isEqualTo(expected));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STOCKTAKE_COLLECTION", matches = ".+")
    void verifiesRealHttpAndDatabaseThroughPostman() throws Exception {
        var cmd = new ArrayList<>(List.of("postman", "collection", "run", System.getenv("STOCKTAKE_COLLECTION"),
                "--ignore-redirects", "--no-report-events", "--timeout", "45000", "--timeout-request", "5000"));
        var vars = new LinkedHashMap<String, Object>();
        vars.put("port", port);
        vars.put("password", password);
        logins.forEach((role, id) -> vars.put(role.name(), id));
        vars.put("warehouse", fixture.warehouse);
        vars.put("warehouseName", WAREHOUSE_NAME);
        vars.put("foreignWarehouse", fixture.foreignWarehouse);
        vars.put("deletedWarehouse", fixture.deletedWarehouse);
        vars.put("inactiveWarehouse", fixture.inactiveWarehouse);
        vars.put("foreignBalance", fixture.foreignBalance);
        vars.put("otherBalance", fixture.otherBalance);
        vars.put("balance", fixture.balances.getFirst());
        vars.put("balanceTwo", fixture.balances.get(1));
        vars.put("overflowBalance", fixture.overflowBalance);
        vars.put("maxBalance", fixture.maxBalance);
        var before = snapshot();
        var counts = counts();
        runPostman(cmd, vars);
        assertThat(counts()).isEqualTo(counts.plus(4, 5));
        assertThat(snapshot()).isEqualTo(before);
    }

    private void runPostman(List<String> cmd, Map<String, Object> vars) throws Exception {
        vars.forEach((key, value) -> {
            cmd.add("--env-var");
            cmd.add(key + "=" + value);
        });

        var process = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        try (var output = process.inputReader(StandardCharsets.UTF_8)) {
            output.lines().map(String::strip)
                    .filter(line -> line.matches("\\|\\s*(requests|assertions)\\s*\\|\\s*\\d+\\s*\\|\\s*\\d+\\s*\\|")
                            || line.matches(".*\\[ST_[A-Z0-9_]+\\].*")
                               && line.matches("[^{}:/]+\\[ST_[A-Z0-9_]+\\][^{}:/]*"))
                    .forEach(line -> System.out.println("STOCKTAKE_POSTMAN " + line));
        }
        assertThat(process.waitFor()).isZero();
    }



    @Test
    void readsIsolatedStocktakePagesAndDetailsWithoutChangingData() throws Exception {
        var fixture = readFixture();
        var before = snapshot();
        var prior = stocktakeRows();
        assertThat(fixture.organization).isNotEqualTo(fixture.single).isNotEqualTo(fixture.reversedRequestId);
        assertThat(stocktakes.findByIdAndOrganizationId(fixture.organization, fixture.reversedRequestId)).isPresent();
        assertThat(stocktakes.findByIdAndOrganizationId(fixture.reversedRequestId, fixture.organization)).isEmpty();

        var empty = fetch(login(fixture.emptyLogin), PATH, 200);
        assertPage(empty, 0, List.of(), 0);
        assertThat(fetch(fixture.token, PATH + "?page=-1", 400).get("code").asString()).isEqualTo("VALIDATION_FAILED");
        assertThat(fetch(fixture.token, PATH + "?size=100", 200).get("content").size()).isEqualTo(21);
        assertPage(fetch(fixture.token, PATH + "?page=9", 200), 9, List.of(), 21);
        for (String path : List.of(PATH, PATH + "/" + fixture.single)) {
            assertThat(fetch(null, path, 401).get("code").asString()).isEqualTo("UNAUTHORIZED");
            for (String loginId : fixture.readLogins) {
                fetch(login(loginId), path, 200);
            }
        }
        for (long id : List.of(MISSING, fixture.foreignStocktake, fixture.reversedRequestId)) {
            assertThat(fetch(fixture.token, PATH + "/" + id, 404).get("code").asString()).isEqualTo("NOT_FOUND");
        }

        var page = trace(() -> getResponse(fixture.token, PATH));
        assertThat(page.response.status).isEqualTo(200);
        var items = page.response.body.get("data").get("content");
        assertPage(page.response.body.get("data"), 0, fixture.pages.get("stocktakes").ids.subList(0, 20), 21);
        assertThat(items.values().stream().map(item -> item.get("warehouseId").asLong()).distinct().count()).isEqualTo(2);
        for (var item : items) {
            assertHeader(item);
        }
        var second = fetch(fixture.token, PATH + "?page=1", 200);
        assertPage(second, 1, List.of(fixture.single), 21);
        assertHeader(second.get("content").get(0));
        assertReadSql("list", page, 2, 1);

        var single = trace(() -> getResponse(fixture.token, PATH + "/" + fixture.single));
        var multiple = trace(() -> getResponse(fixture.token, PATH + "/" + fixture.multiple));
        assertDetail(single, fixture.organization, 1);
        assertDetail(multiple, fixture.organization, 20);
        assertReadSql("detail1", single, 1, 0);
        assertReadSql("detail20", multiple, 1, 0);
        assertThat(single.response.body.get("data").get("status").asString()).isEqualTo("IN_PROGRESS");
        var initial = single.response.body.get("data").get("lines").get(0);
        assertQuantity(initial, null, 0, null);
        var counted = multiple.response.body.get("data").get("lines");
        assertQuantity(counted.get(0), 0, 0, -100);
        assertQuantity(counted.get(1), 90, 0, -10);
        assertQuantity(counted.get(2), 110, 0, 10);
        assertQuantity(counted.get(3), 100, 0, 0);
        assertQuantity(counted.get(4), 90, -3, -7);
        var adjusted = fetch(fixture.token, PATH + "/" + fixture.adjusted, 200);
        assertThat(adjusted.get("status").asString()).isEqualTo("ADJUSTED");
        assertQuantity(adjusted.get("lines").get(0), 90, -10, 0);
        long balance = initial.get("inventoryBalanceId").asLong();
        assertThat(jdbc.queryForObject("select available_quantity from inventory_balance_tb where id=?", Integer.class,
                balance)).isEqualTo(136);
        assertThat(initial.get("systemQuantity").asInt()).isEqualTo(100);
        assertThat(stocktakeRows()).isEqualTo(prior);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void preservesInventoryPaginationContracts() throws Exception {
        var fixture = readFixture();
        var before = snapshot();
        var prior = stocktakeRows();
        for (var page : fixture.pages.values()) {
            assertPage(fetch(fixture.token, page.path, 200), 0, page.ids.subList(0, Math.min(20, page.ids.size())),
                    page.ids.size());
            assertPage(fetch(fixture.token, page.path + (page.path.contains("?") ? "&" : "?") + "page=1", 200),
                    1, page.ids.subList(Math.min(20, page.ids.size()), page.ids.size()), page.ids.size());
        }
        assertThat(stocktakeRows()).isEqualTo(prior);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STOCKTAKE_READ_COLLECTION", matches = ".+")
    void verifiesReadContractsOverPostmanHttp() throws Exception {
        var fixture = readFixture();
        var vars = new LinkedHashMap<String, Object>();
        vars.put("port", port);
        vars.put("password", password);
        vars.put("ORG_ADMIN", fixture.adminLogin);
        vars.put("QUALITY_STAFF", fixture.staffLogin);
        vars.put("EMPTY", fixture.emptyLogin);
        vars.put("single", fixture.single);
        vars.put("multiple", fixture.multiple);
        vars.put("adjusted", fixture.adjusted);
        vars.put("foreign", fixture.foreignStocktake);
        vars.put("reverse", fixture.reversedRequestId);
        // Leave the JSON arrays out of the command line to avoid quoting issues on Windows.
        fixture.pages.forEach((key, page) -> vars.put(key + "Ids",
                String.join(",", page.ids.stream().map(String::valueOf).toList())));
        var before = snapshot();
        var prior = stocktakeRows();
        var cmd = new ArrayList<>(List.of("postman", "collection", "run", System.getenv("STOCKTAKE_READ_COLLECTION"),
                "--ignore-redirects", "--no-report-events", "--timeout", "45000", "--timeout-request", "5000"));
        System.out.println("STOCKTAKE_READ_POSTMAN");
        runPostman(cmd, vars);
        assertThat(snapshot()).isEqualTo(before);
        assertThat(stocktakeRows()).isEqualTo(prior);
    }

    private void assertReadSql(String scenario, Recorded result, long headers, long count) {
        var selects = result.sql.selects();
        long header = result.sql.selectsFrom("stocktake_tb");
        long details = result.sql.selectsFrom("stocktake_line_tb");
        long auth = result.sql.selectsFrom("user_tb") + result.sql.selectsFrom("user_role_tb")
                + result.sql.selectsFrom("refresh_token_tb");
        long subscription = result.sql.selectsFrom("subscription_tb");
        System.out.printf("STOCKTAKE_READ_SQL %s header=%d lines=%d total=%d auth=%d subscription=%d%n",
                scenario, header, details, selects.size(), auth, subscription);
        assertThat(header).isEqualTo(headers);
        assertThat(details).isEqualTo(2 - headers);
        assertThat(selects.stream().filter(sql -> sql.startsWith("select count(")).count()).isEqualTo(count);
        assertThat(selects.stream().filter(sql -> sql.contains(" from stocktake_tb ") && !sql.startsWith("select count(")))
                .allMatch(sql -> sql.contains(" join warehouse "));
        assertThat(result.sql.selectsFrom("warehouse")).isZero();
        assertThat(selects.size() - auth - subscription).isEqualTo(2);
        assertThat(result.sql.statements).allMatch(sql -> sql.startsWith("select "));
    }

    private void assertDetail(Recorded result, long organization, int size) {
        assertThat(result.response.status).isEqualTo(200);
        var data = result.response.body.get("data");
        assertHeader(data);
        var expected = lines.findAllByStocktakeIdAndOrganizationId(result.response.id(), organization);
        var items = data.get("lines");
        assertThat(items.size()).isEqualTo(size);
        assertThat(expected).hasSize(size);
        assertThat(items.values().stream().map(item -> item.get("stocktakeLineId").asLong()).toList())
                .containsExactlyElementsOf(expected.stream().map(StocktakeLine::getId).sorted().toList());
        for (int i = 0; i < size; i++) {
            var item = items.get(i);
            var balance = expected.get(i).getInventoryBalance();
            var lot = balance.getInventoryLot();
            var product = lot.getProduct();
            var location = balance.getStorageLocation();
            assertThat(item.get("inventoryBalanceId").asLong()).isEqualTo(balance.getId());
            assertThat(item.get("productId").asLong()).isEqualTo(product.getId());
            assertThat(item.get("sku").asString()).isEqualTo(product.getSku());
            assertThat(item.get("productName").asString()).isEqualTo(product.getName());
            assertThat(item.get("inventoryLotId").asLong()).isEqualTo(lot.getId());
            assertThat(item.get("lotNumber").asString()).isEqualTo(lot.getLotNumber());
            assertThat(item.get("expirationDate").asString()).isEqualTo(lot.getExpirationDate().toString());
            assertThat(item.get("storageLocationId").asLong()).isEqualTo(location.getId());
            assertThat(item.get("locationCode").asString()).isEqualTo(location.getCode());
            assertThat(item.get("systemQuantity").asInt()).isEqualTo(100);
        }
        for (String key : List.of("productId", "inventoryLotId", "storageLocationId")) {
            assertThat(items.values().stream().map(item -> item.get(key).asLong()).distinct().count()).isEqualTo(size);
        }
    }

    private void assertHeader(JsonNode item) {
        var expected = stocktakes.findById(item.get("id").asLong()).orElseThrow();
        var warehouseName = jdbc.queryForObject("select name from warehouse where id=?", String.class,
                expected.getWarehouse().getId());
        assertThat(item.get("warehouseId").asLong()).isEqualTo(expected.getWarehouse().getId());
        assertThat(item.get("warehouseName").asString()).isEqualTo(warehouseName);
        assertThat(item.get("status").asString()).isEqualTo(expected.getStatus().name());
        assertThat(LocalDateTime.parse(item.get("startedAt").asString())).isEqualTo(expected.getStartedAt());
        if (expected.getCompletedAt() == null) {
            assertThat(item.get("completedAt").isNull()).isTrue();
        } else {
            assertThat(LocalDateTime.parse(item.get("completedAt").asString())).isEqualTo(expected.getCompletedAt());
        }
    }

    private void assertQuantity(JsonNode item, Integer counted, int adjusted, Integer remaining) {
        assertThat(item.get("countedQuantity").isNull() ? null : item.get("countedQuantity").asInt()).isEqualTo(counted);
        assertThat(item.get("adjustedQuantity").asInt()).isEqualTo(adjusted);
        assertThat(item.get("remainingQuantity").isNull() ? null : item.get("remainingQuantity").asInt())
                .isEqualTo(remaining);
    }

    private void assertPage(JsonNode body, int page, List<Long> ids, int total) {
        assertThat(body.get("content").values().stream().map(item -> item.get("id").asLong()).toList())
                .containsExactlyElementsOf(ids);
        assertThat(body.get("page").asInt()).isEqualTo(page);
        assertThat(body.get("size").asInt()).isEqualTo(20);
        assertThat(body.get("totalElements").asInt()).isEqualTo(total);
        assertThat(body.get("totalPages").asInt()).isEqualTo((total + 19) / 20);
    }

    private JsonNode fetch(String token, String path, int expected) throws Exception {
        var result = getResponse(token, path);
        assertThat(result.status).as(path).isEqualTo(expected);
        return expected == 200 ? result.body.get("data") : result.body;
    }

    private Response getResponse(String token, String path) throws Exception {
        var request = get(java.net.URI.create(path));
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, token);
        }
        var result = mvc.perform(request).andReturn().getResponse();
        return new Response(result.getStatus(), json.readTree(result.getContentAsByteArray()));
    }

    private ReadFixture readFixture() throws Exception {
        if (readFixture != null) {
            return readFixture;
        }
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String adminLogin = "read-admin-" + suffix;
        String staffLogin = "read-quality-" + suffix;
        String emptyLogin = "read-empty-" + suffix;
        var readLogins = new ArrayList<>(List.of(adminLogin, staffLogin));
        var data = tx.execute(status -> {
            long crossId = Math.max(jdbc.queryForObject("select coalesce(max(id),0) from stocktake_tb", Long.class),
                    jdbc.queryForObject("select coalesce(max(id),0) from organization_tb", Long.class)) + 100;
            jdbc.update("insert into organization_tb(id,status,name) values (?,'ACTIVE',?)", crossId, "Read " + suffix);
            long trapOrganization = crossId + 100;
            jdbc.update("insert into organization_tb(id,status,name) values (?,'ACTIVE',?)",
                    trapOrganization, "Read foreign " + suffix);
            var org = em.getReference(Organization.class, crossId);
            var foreign = em.getReference(Organization.class, trapOrganization);
            var foreignWarehouse = warehouse(foreign, "MAIN", "Foreign read warehouse", InventoryStatus.ACTIVE);
            long foreignBalanceId = balance(foreign, "FOREIGN", location(foreignWarehouse, "FOREIGN", 15), 15, 0, 0, 42);
            var empty = persist(new Organization("Empty " + suffix));
            subscribe(empty, "EM-" + suffix);
            subscribe(org, "RD-" + suffix);
            var admin = readUser(org, adminLogin, RoleCode.ORG_ADMIN);
            // 업무 변경 API 접근에 필요한 활성 구독을 생성한다.
            ReturnSubscriptionFixture.create(em, org.getId(), admin.getId());
            readUser(org, staffLogin, RoleCode.QUALITY_STAFF);
            for (RoleCode role : List.of(RoleCode.INVENTORY_STAFF, RoleCode.INBOUND_STAFF, RoleCode.OUTBOUND_STAFF)) {
                String loginId = "read-" + role.ordinal() + "-" + suffix;
                readUser(org, loginId, role);
                readLogins.add(loginId);
            }
            var emptyAdmin = readUser(empty, emptyLogin, RoleCode.ORG_ADMIN);

            // 다른 조직의 데이터 접근 제한도 구독이 활성화된 상태에서 검증한다.
            ReturnSubscriptionFixture.create(em, empty.getId(), emptyAdmin.getId());
            var category = persist(ProductCategory.builder().organization(org).name("Read")
                    .categoryGroup(ProductCategoryGroup.DAIRY).build());

            jdbc.update("""
                    insert into stocktake_tb (id, organization_id, warehouse_id, status, started_at)
                    values (?, ?, ?, 'IN_PROGRESS', now())
                    """, crossId, trapOrganization, foreignWarehouse.getId());
            jdbc.update("""
                    insert into stocktake_line_tb
                    (stocktake_id, inventory_balance_id, system_quantity, adjusted_quantity, balance_version,
                     expected_balance_version)
                    values (?, ?, 15, 0, 42, 42)
                    """, crossId, foreignBalanceId);

            var warehouses = new ArrayList<Warehouse>();
            var balances = new ArrayList<Long>();
            var suppliers = new ArrayList<Long>();
            var products = new ArrayList<Long>();
            var transactions = new ArrayList<Long>();
            var expiring = new ArrayList<Long>();
            var later = new ArrayList<Long>();
            var today = LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
            var main = warehouse(org, "W20", "Read main", InventoryStatus.ACTIVE);
            warehouses.add(main);
            for (int i = 0; i < 21; i++) {
                String code = "P%02d".formatted(20 - i);
                if (i > 0) {
                    warehouses.add(warehouse(org, "W%02d".formatted(20 - i), "Read warehouse " + i, InventoryStatus.ACTIVE));
                }
                suppliers.add(persist(Supplier.builder().organization(org).code(code).name(code).build()).getId());
                var product = persist(Product.builder().organization(org).category(category)
                        .categoryGroup(ProductCategoryGroup.DAIRY).sku(code)
                        .name("Read " + code).storageType(StorageType.AMBIENT).status(InventoryStatus.ACTIVE).build());
                products.add(product.getId());
                var lot = persist(new InventoryLot(product, "LOT-" + code, today.minusDays(5), today.plusDays(i % 2 + 1)));
                var storage = location(i == 20 ? warehouses.getLast() : main, "LOC-" + code, 100);
                var balance = persist(InventoryBalance.builder().inventoryLot(lot).storageLocation(storage).build());
                jdbc.update("update inventory_balance_tb set available_quantity=100, version=7 where id=?", balance.getId());
                balances.add(balance.getId());
                (i % 2 == 0 ? expiring : later).add(balance.getId());
                var history = persist(InventoryTransaction.putaway(balance, 100, balance.getId(), admin));
                jdbc.update("update inventory_transaction_tb set created_at=? where id=?",
                        LocalDateTime.of(2026, 1, 1, 1, 0), history.getId());
                transactions.add(history.getId());
            }
            expiring.addAll(later);
            warehouse(org, "DELETED", "Deleted read", InventoryStatus.DELETED);
            persist(Supplier.builder().organization(foreign).code("FOREIGN-" + suffix).name("Foreign").build());
            persist(Supplier.builder().organization(org).code("DELETED").name("Deleted").status(InventoryStatus.DELETED).build());
            persist(Product.builder().organization(org).sku("OTHER").name("Outside category")
                    .storageType(StorageType.AMBIENT).build());
            var foreignBalance = em.getReference(InventoryBalance.class, foreignBalanceId);
            persist(InventoryTransaction.putaway(foreignBalance, 15, foreignBalanceId, admin));
            return new ReadData(crossId, trapOrganization, main.getId(), warehouses.getLast().getId(), admin.getId(), balances, Map.of(
                    "warehouses", new ReadPage("/api/warehouses", warehouses.reversed().stream().map(Warehouse::getId).toList()),
                    "suppliers", new ReadPage("/api/suppliers?sort=CODE", suppliers.reversed()),
                    "products", new ReadPage("/api/products?sort=SKU&categoryGroup=DAIRY", products.reversed()),
                    "inventory", new ReadPage("/api/inventory", balances),
                    "expiring", new ReadPage("/api/inventory/expiring", expiring),
                    "transactions", new ReadPage("/api/inventory/transactions", transactions.reversed())));
        });

        long single = createReadStocktake(adminLogin, data.warehouse, data.balances.subList(0, 1));
        long multiple = createReadStocktake(adminLogin, data.warehouse, data.balances.subList(0, 20));
        var ids = new ArrayList<>(List.of(single, multiple));
        String token = login(adminLogin);
        for (int i = 2; i < 21; i++) {
            var created = submit(token, request(i == 20 ? data.otherWarehouse : data.warehouse,
                    List.of(data.balances.get(i))));
            assertThat(created.status).isEqualTo(201);
            ids.add(created.id());
        }
        var completedAt = LocalDateTime.of(2026, 1, 2, 12, 0, 1);
        var startedAt = completedAt.minusHours(1);
        jdbc.update("update stocktake_tb set status='COMPLETED',started_at=?,completed_at=? where id=?",
                startedAt, completedAt, multiple);
        jdbc.update("update stocktake_tb set status='ADJUSTED',started_at=?,completed_at=? where id=?",
                startedAt, completedAt, ids.get(3));
        var detailLines = lines.findAllByStocktakeIdAndOrganizationId(multiple, data.organization);
        int[] counts = {0, 90, 110, 100, 90};
        for (int i = 0; i < counts.length; i++) {
            jdbc.update("update stocktake_line_tb set counted_quantity=?, adjusted_quantity=? where id=?",
                    counts[i], i == 4 ? -3 : 0, detailLines.get(i).getId());
        }
        long adjustedLine = lines.findAllByStocktakeIdAndOrganizationId(ids.get(3), data.organization).getFirst().getId();
        jdbc.update("update stocktake_line_tb set counted_quantity=90, adjusted_quantity=-10 where id=?", adjustedLine);
        for (long line : List.of(detailLines.get(4).getId(), adjustedLine)) {
            jdbc.update("""
                    insert into inventory_adjustment_tb (stocktake_line_id,quantity_delta,reason_type,reason,approver_id,request_id)
                    values (?,?,'COUNT_ERROR','Read fixture',?,?)
                    """, line, line == adjustedLine ? -10 : -3, data.approver, UUID.randomUUID().toString());
        }
        jdbc.update("update inventory_balance_tb set available_quantity=136, quarantined_quantity=1, version=8 where id=?",
                data.balances.getFirst());
        var pages = new LinkedHashMap<>(data.pages);
        pages.put("stocktakes", new ReadPage(PATH, ids.reversed()));
        pages.put("quarantined", new ReadPage("/api/inventory?status=QUARANTINED", List.of(data.balances.getFirst())));
        readFixture = new ReadFixture(data.organization, adminLogin, staffLogin, emptyLogin, token,
                single, multiple, ids.get(3), data.organization, data.trapOrganization, Map.copyOf(pages),
                List.copyOf(readLogins));
        return readFixture;
    }

    // 변경 요청에 필요한 구독
    private void subscribe(Organization org, String code) {
        var plan = persist(SubscriptionPlan.create(code, "Fixture", BigDecimal.TEN, "KRW"));
        var key = persist(BillingKey.create(org, "fixture-" + code, "Fixture"));
        var subscription = Subscription.create(org, plan, key);
        subscription.activate(LocalDateTime.now());
        persist(subscription);
    }

    private User readUser(Organization org, String loginId, RoleCode role) {
        var user = persist(new User(null, loginId, encoder.encode(password), "Read fixture", org, UserStatus.ACTIVE));
        persist(new UserRole(user, roleRepository.findByRoleCode(role)));
        return user;
    }

    private long createReadStocktake(String loginId, long warehouse, List<Long> balances) throws Exception {
        var created = submit(login(loginId), request(warehouse, balances));
        assertThat(created.status).isEqualTo(201);
        return created.id();
    }

    private record ReadPage(String path, List<Long> ids) {}
    private record ReadData(long organization, long trapOrganization, long warehouse, long otherWarehouse, long approver,
                            List<Long> balances, Map<String, ReadPage> pages) {}
    private record ReadFixture(long organization, String adminLogin, String staffLogin, String emptyLogin,
                               String token, long single, long multiple, long adjusted, long foreignStocktake,
                               long reversedRequestId, Map<String, ReadPage> pages, List<String> readLogins) {}


    private static final String ADJUST = "/api/inventory/adjustments";

    @ParameterizedTest(name = "{0}, repetition={1}")
    @org.junit.jupiter.params.provider.CsvSource({
            "E,1", "E,2", "E,3", "F,1", "F,2", "F,3",
            "G,1", "G,2", "G,3", "H,1", "H,2", "H,3"
    })
    @EnabledIfEnvironmentVariable(named = "ISSUE161_MYSQL", matches = "true")
    void issue161CancelVersusApproval(String scenario, int repetition) throws Exception {
        assertThat(jdbc.queryForObject("select database()", String.class)).isEqualTo("wms_issue7_test");
        boolean partial = scenario.equals("H");
        boolean cancelFirst = scenario.equals("E") || scenario.equals("G");
        var w = work(partial ? 2 : 1, 70, 20, 10, 300, partial ? 200 : 100);
        complete(w, partial ? new Integer[]{90, 100} : new Integer[]{90});
        String cancel = PATH + "/" + w.id + "/cancel";
        int delta = partial ? -5 : -10;
        UUID requestId = UUID.randomUUID();
        String body = json.writeValueAsString(approval(w, w.line(), delta, requestId));
        var before = snapshot();
        long priorAdjustments = jdbc.queryForObject("select count(*) from inventory_adjustment_tb", Long.class);
        long priorAudit = issue161AuditCount();
        assertThat(jdbc.queryForObject("select status from stocktake_tb where id=?", String.class, w.id))
                .isEqualTo("COMPLETED");

        CheckedRequest cancellation = () -> postJson(authorization, cancel, "");
        CheckedRequest approvalRequest = () -> postJson(authorization, ADJUST, body);
        var race = Issue161MysqlRace.run(jdbc, cancelFirst ? cancellation::go : approvalRequest::go,
                cancelFirst && !scenario.equals("G") ? approvalRequest::go : cancellation::go);
        var after = tx.execute(s -> snapshot());
        String state = jdbc.queryForObject("select status from stocktake_tb where id=?", String.class, w.id);
        var adjustments = jdbc.queryForList("""
                select a.id, a.stocktake_line_id, a.quantity_delta, a.request_id
                from inventory_adjustment_tb a join stocktake_line_tb l on l.id=a.stocktake_line_id
                where l.stocktake_id=?
                """, w.id);
        long cancellations = jdbc.queryForObject("""
                select count(*) from audit_log_tb where action='STOCKTAKE_CANCELLED'
                  and target_type='STOCKTAKE' and target_id=? and organization_id=? and user_id=?
                """, Long.class, w.id, fixture.org, adminId());
        System.out.printf("ISSUE161_CASE %s run=%d status=%s adjustments=%d cancelAudit=%d http=%d/%d%n",
                scenario, repetition, state, adjustments.size(), cancellations,
                race.leader().status, race.follower().status);
        assertThat(race.lock()).isEqualTo("stocktake_tb:" + w.id);
        assertThat(race.leader().status).isEqualTo(cancelFirst ? 200 : 201);
        assertThat(race.follower().status).isEqualTo(409);
        assertThat(race.follower().body.path("code").asString()).isEqualTo("INVALID_STATE");
        assertThat(issue161AuditCount()).isEqualTo(priorAudit + 1);
        assertThat(cancellations).isEqualTo(cancelFirst ? 1 : 0);
        assertThat(jdbc.queryForObject("select count(*) from inventory_adjustment_tb", Long.class))
                .isEqualTo(priorAdjustments + (cancelFirst ? 0 : 1));
        if (cancelFirst) {
            assertThat(state).isEqualTo("CANCELLED");
            assertThat(adjustments).isEmpty();
            assertThat(after).isEqualTo(before);
        } else {
            assertThat(state).isEqualTo(partial ? "COMPLETED" : "ADJUSTED");
            assertThat(race.leader().body.path("data").path("remainingQuantity").asInt())
                    .isEqualTo(partial ? -5 : 0);
            long adjustmentId = race.leader().id();
            assertThat(adjustments).containsExactly(Map.of("id", adjustmentId, "stocktake_line_id", w.line(),
                    "quantity_delta", delta, "request_id", requestId.toString()));
            assertThat(after.history).hasSize(before.history.size() + 1).containsAll(before.history);
            assertThat(after.history.getLast()).containsAllEntriesOf(Map.of(
                    "type", "ADJUSTMENT", "inventory_balance_id", w.balance(), "reference_id", adjustmentId,
                    "reference_type", "INVENTORY_ADJUSTMENT", "available_delta", delta,
                    "allocated_delta", 0, "quarantined_delta", 0));
            assertThat(jdbc.queryForObject("""
                    select count(*) from audit_log_tb where action='INVENTORY_ADJUSTMENT'
                      and target_type='INVENTORY_ADJUSTMENT' and target_id=? and organization_id=? and user_id=?
                    """, Long.class, adjustmentId, fixture.org, adminId())).isOne();
            var expectedBalances = before.balances.stream().map(row -> {
                var expected = new LinkedHashMap<>(row);
                if (row.get("id").equals(w.balance())) {
                    expected.put("available_quantity", 70 + delta);
                    expected.put("version", 8L);
                }
                return expected;
            }).toList();
            assertThat(after.balances).isEqualTo(expectedBalances);
            assertThat(after.locations).isEqualTo(before.locations.stream().map(row ->
                    row.get("id").equals(w.location)
                            ? Map.of("id", w.location, "used_capacity", (partial ? 200 : 100) + delta)
                            : row).toList());
        }
    }

    private long issue161AuditCount() {
        return jdbc.queryForObject("""
                select count(*) from audit_log_tb where organization_id=?
                  and action in ('STOCKTAKE_CANCELLED','INVENTORY_ADJUSTMENT')
                """, Long.class, fixture.org);
    }

    private record Work(long id, List<Long> lines, List<Long> balances, long location) {
        long line() { return lines.getFirst(); }
        long balance() { return balances.getFirst(); }
    }

    private Work work(int count, int available, int allocated, int quarantined, int capacity, int used) throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 12);
        var fixtureData = tx.execute(s -> {
            var org = em.getReference(Organization.class, fixture.org);
            var warehouse = em.getReference(Warehouse.class, fixture.warehouse);
            var place = persist(StorageLocation.builder().warehouse(warehouse).code(suffix)
                    .storageType(StorageType.AMBIENT).capacity(capacity).usedCapacity(used).build());
            var balances = new ArrayList<Long>();
            for (int i = 0; i < count; i++) {
                balances.add(balance(org, suffix + "-" + i, place, available, allocated, quarantined, 7));
            }
            return Map.entry(place.getId(), List.copyOf(balances));
        });
        return registerWork(fixtureData.getValue(), fixtureData.getKey());
    }

    private Work registerWork(List<Long> balances, long location) throws Exception {
        var result = submit(authorization, request(fixture.warehouse, balances));
        assertThat(result.status).isEqualTo(201);
        return new Work(result.id(), lines.findAllByStocktakeIdAndOrganizationId(result.id(), fixture.org)
                .stream().map(StocktakeLine::getId).toList(), balances, location);
    }

    @Test
    void cancelsStaleStocktakeWithoutChangingInventory() throws Exception {
        var w = work(1, 10, 0, 0, 100, 10);
        String path = PATH + "/" + w.id + "/cancel";
        jdbc.update("update inventory_balance_tb set version=version+1 where id=?", w.balance());
        rejectUnchanged(authorization, completePath(w), countBody(w, 9), 409);
        rejectUnchanged(null, path, "", 401);
        for (var role : List.of(RoleCode.INBOUND_STAFF, RoleCode.OUTBOUND_STAFF, RoleCode.QUALITY_STAFF)) {
            rejectUnchanged(login(role), path, "", 403);
        }
        rejectUnchanged(authorization, PATH + "/9223372036854775807/cancel", "", 404);
        var token = login(RoleCode.INVENTORY_STAFF);
        var before = snapshot();
        long audits = rowCount("audit_log_tb");
        var response = postJson(token, path, "");
        assertThat(response.status).isEqualTo(200);
        assertThat(response.body.path("data").path("status").asString()).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("select status from stocktake_tb where id=?", String.class, w.id))
                .isEqualTo("CANCELLED");
        assertThat(snapshot()).isEqualTo(before);
        assertThat(rowCount("audit_log_tb")).isEqualTo(audits + 1);
        rejectUnchanged(authorization, path, "", 409);
        rejectUnchanged(authorization, completePath(w), countBody(w, 9), 409);
        assertThat(registerWork(w.balances, w.location).id).isNotEqualTo(w.id);
    }

    @Test
    void cancelsCompletedWorkOnlyBeforeFirstApproval() throws Exception {
        var w = work(1, 10, 0, 0, 100, 10);
        complete(w, 8);
        var before = snapshot();
        assertThat(postJson(authorization, PATH + "/" + w.id + "/cancel", "").status).isEqualTo(200);
        assertThat(snapshot()).isEqualTo(before);
        rejectUnchanged(authorization, ADJUST, json.writeValueAsString(
                approval(w, w.line(), -1, UUID.randomUUID())), 409);

        var next = registerWork(w.balances, w.location);
        complete(next, 8);
        for (int i = 0; i < 2; i++) {
            var body = json.writeValueAsString(approval(next, next.line(), -1, UUID.randomUUID()));
            assertThat(postJson(authorization, ADJUST, body).status).isEqualTo(201);
            rejectUnchanged(authorization, PATH + "/" + next.id + "/cancel", "", 409);
        }
    }

    @Test
    void closesPartiallyAdjustedStocktakeAndRejectsFurtherApproval() throws Exception {
        var w = work(1, 10, 0, 0, 100, 10);
        complete(w, 8);
        String close = PATH + "/" + w.id + "/close";
        // 조정 전에는 마감 대신 취소
        rejectUnchanged(authorization, close, "", 409);
        assertThat(postJson(authorization, ADJUST,
                json.writeValueAsString(approval(w, w.line(), -1, UUID.randomUUID()))).status).isEqualTo(201);
        rejectUnchanged(login(RoleCode.INVENTORY_STAFF), close, "", 403);
        var before = snapshot();

        var response = postJson(authorization, close, "");

        assertThat(response.status).isEqualTo(200);
        assertThat(response.body.path("data").path("status").asString()).isEqualTo("CLOSED");
        assertThat(snapshot()).isEqualTo(before);
        rejectUnchanged(authorization, ADJUST,
                json.writeValueAsString(approval(w, w.line(), -1, UUID.randomUUID())), 409);
        rejectUnchanged(authorization, close, "", 409);
    }

    @Test
    void deletionRequiresAllThreeStockQuantitiesToBeZero() throws Exception {
        for (int i = 0; i < 4; i++) {
            var w = work(1, i == 0 ? 1 : 0, i == 1 ? 1 : 0, i == 2 ? 1 : 0, 100, i == 3 ? 0 : 1);
            Long product = jdbc.queryForObject("""
                    select l.product_id from inventory_balance_tb b
                    join inventory_lot_tb l on l.id=b.inventory_lot_id where b.id=?
                    """, Long.class, w.balance());
            var before = snapshot();
            for (var path : List.of("/api/products/" + product,
                    "/api/storage-locations/" + w.location + "?warehouseId=" + fixture.warehouse)) {
                var result = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(path)
                        .header(HttpHeaders.AUTHORIZATION, authorization)).andReturn().getResponse();
                assertThat(result.getStatus()).as("%s case %s", path, i).isEqualTo(i == 3 ? 204 : 409);
            }
            assertThat(snapshot()).isEqualTo(before);
        }
    }


    private String completePath(Work w) { return PATH + "/" + w.id + "/complete"; }

    private String countBody(Work w, Integer... counts) {
        var quantities = new ArrayList<Map<String, Object>>();
        for (int i = counts.length - 1; i >= 0; i--) {
            var row = new LinkedHashMap<String, Object>();
            row.put("stocktakeLineId", w.lines.get(i));
            row.put("countedQuantity", counts[i]);
            quantities.add(row);
        }
        return json.writeValueAsString(Map.of("lines", quantities));
    }

    private Map<String, Object> approval(Work w, long line, int delta, UUID id) {
        return new LinkedHashMap<>(Map.of("stocktakeId", w.id, "stocktakeLineId", line, "quantityDelta", delta,
                "reasonType", "LOSS", "reason", " Fixture adjustment ", "requestId", id.toString()));
    }

    private Response postJson(String token, String path, String body) throws Exception {
        var request = post(path).contentType(MediaType.APPLICATION_JSON).content(body);
        if (token != null) request.header(HttpHeaders.AUTHORIZATION, token);
        var result = mvc.perform(request).andReturn().getResponse();
        return new Response(result.getStatus(), json.readTree(result.getContentAsByteArray()));
    }

    private void complete(Work w, Integer... counts) throws Exception {
        var result = postJson(authorization, completePath(w), countBody(w, counts));
        assertThat(result.status).as("completion %s", result.body.path("code").asString()).isEqualTo(200);
    }

    private List<?> finalState() {
        return List.of(snapshot(), stocktakeRows(), jdbc.queryForList("select * from audit_log_tb order by id"));
    }

    private void rejectUnchanged(String token, String path, String body, int status) throws Exception {
        var before = finalState();
        var result = postJson(token, path, body);
        assertThat(finalState()).isEqualTo(before);
        assertThat(result.status).as("%s returned %s", path, result.body.path("code").asString()).isEqualTo(status);
    }

    @Test
    void completesReversedLinesAndLeavesPhysicalStockUntouched() throws Exception {
        var timestampMatches = new ArrayList<Boolean>();
        for (int count : List.of(1, 20)) {
            var w = work(count, 70, 20, 10, 4000, 2500);
            var stock = snapshot();
            var adjustment = jdbc.queryForList("select * from inventory_adjustment_tb order by id");
            var audit = jdbc.queryForList("select * from audit_log_tb order by id");
            var inputs = new Integer[count];
            for (int i = 0; i < count; i++) inputs[i] = new int[]{0, 90, 100, 110}[i % 4];
            String token = login(RoleCode.INVENTORY_STAFF);
            var result = trace(() -> postJson(token, completePath(w), countBody(w, inputs)));
            assertThat(result.response.status).isEqualTo(200);
            var data = result.response.body.get("data");
            var readBack = fetch(authorization, PATH + "/" + w.id, 200);
            timestampMatches.add(data.get("completedAt").equals(readBack.get("completedAt")));
            var responseFields = (tools.jackson.databind.node.ObjectNode) data.deepCopy();
            var storedFields = (tools.jackson.databind.node.ObjectNode) readBack.deepCopy();
            responseFields.remove("completedAt");
            storedFields.remove("completedAt");
            assertThat(responseFields).isEqualTo(storedFields);
            assertThat(data.get("status").asString()).isEqualTo("COMPLETED");
            assertThat(data.get("completedAt").isNull()).isFalse();
            for (int i = 0; i < count; i++) {
                assertQuantity(data.get("lines").get(i), inputs[i], 0, inputs[i] - 100);
            }
            assertThat(snapshot()).isEqualTo(stock);
            assertThat(jdbc.queryForList("select * from inventory_adjustment_tb order by id")).isEqualTo(adjustment);
            assertThat(jdbc.queryForList("select * from audit_log_tb order by id")).isEqualTo(audit);
            long version = result.sql.selects().stream().filter(s -> s.startsWith("select version")
                    || s.startsWith("select b1_0.version")).count();
            long updates = result.sql.statements.stream().filter(s -> s.startsWith("update stocktake")).count();
            assertThat(updates).isEqualTo(count + 1);
            System.out.printf("STOCKTAKE_FINAL_COMPLETE lines=%d selects=%d balance_selects=%d version_pattern=%d updates=%d completed_at_equal=%s%n",
                    count, result.sql.selects().size(), result.sql.selectsFrom("inventory_balance_tb"), version, updates,
                    timestampMatches.getLast());
        }
        assertThat(timestampMatches).as("completion timestamp must match GET after commit").containsOnly(true);
    }

    @Test
    void timestampsMatchAcrossHttpResponsesAndDatabaseAtFullPrecision() throws Exception {
        var fixtureWork = work(1, 100, 0, 0, 200, 100);
        var start = sendHttp(PATH, request(fixture.warehouse, fixtureWork.balances)).get(15, TimeUnit.SECONDS);
        assertThat(start.statusCode()).isEqualTo(201);
        var registered = json.readTree(start.body()).path("data");
        long id = registered.path("id").asLong();
        var lineIds = lines.findAllByStocktakeIdAndOrganizationId(id, fixture.org).stream().map(StocktakeLine::getId).toList();
        var w = new Work(id, lineIds, fixtureWork.balances, fixtureWork.location);
        assertTimestamps(w, registered.path("startedAt").asString(), null);
        var response = sendHttp(completePath(w), countBody(w, 95)).get(15, TimeUnit.SECONDS);
        assertThat(response.statusCode()).isEqualTo(200);
        var completed = json.readTree(response.body()).path("data");
        assertThat(completed.path("startedAt")).isEqualTo(registered.path("startedAt"));
        assertTimestamps(w, registered.path("startedAt").asString(), completed.path("completedAt").asString());
        System.out.println("STOCKTAKE_FINAL_TIME registration=201 completion=200 list_detail_db_match=true microseconds=true");
    }

    private void assertTimestamps(Work w, String started, String completed) throws Exception {
        var detail = fetchHttp(PATH + "/" + w.id);
        var page = fetchHttp(PATH);
        var summary = new ArrayList<JsonNode>();
        page.path("content").forEach(row -> {
            if (row.path("id").asLong() == w.id) summary.add(row);
        });
        assertThat(summary).hasSize(1);
        for (var row : List.of(detail, summary.getFirst())) {
            assertThat(row.path("startedAt").asString()).isEqualTo(started);
            if (completed == null) assertThat(row.path("completedAt").isNull()).isTrue();
            else assertThat(row.path("completedAt").asString()).isEqualTo(completed);
        }
        for (var column : List.of("started_at", "completed_at")) {
            var stored = jdbc.queryForObject("select " + column + " from stocktake_tb where id=?",
                    LocalDateTime.class, w.id);
            String raw = column.equals("started_at") ? started : completed;
            if (raw == null) {
                assertThat(stored).isNull();
            } else {
                var parsed = LocalDateTime.parse(raw);
                assertThat(parsed).isEqualTo(stored);
                assertThat(parsed.getNano() % 1_000).isZero();
                assertThat(raw).matches(".*:[0-9]{2}(\\.[0-9]{1,6})?");
            }
        }
    }

    private JsonNode fetchHttp(String path) throws Exception {
        var get = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(15)).header(HttpHeaders.AUTHORIZATION, authorization).GET().build();
        var response = http.send(get, java.net.http.HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body()).path("data");
    }

    @Test
    void measuresAdjustmentSqlForOneAndTwentyLines() throws Exception {
        for (int count : List.of(1, 20)) {
            var w = work(count, 100, 0, 0, 3000, 100 * count);
            var counts = new Integer[count];
            Arrays.fill(counts, 100);
            counts[0] = 95;
            complete(w, counts);
            String body = json.writeValueAsString(approval(w, w.line(), -5, UUID.randomUUID()));
            var result = trace(() -> postJson(authorization, ADJUST, body));
            assertThat(result.response.status).isEqualTo(201);
            var statements = result.sql.statements;
            long updates = statements.stream().filter(sql -> sql.startsWith("update ")).count();
            var lineReads = result.sql.selects().stream().filter(sql -> sql.contains(" from stocktake_line_tb ")).toList();
            long byLineId = lineReads.stream().filter(sql -> sql.matches(".* where [a-z0-9_]+\\.id=\\?.*")).count();
            long idOnlyLocks = lineReads.stream().filter(this::selectsOnlyIdForUpdate).count();
            var targets = result.sql.selects().stream()
                    .map(sql -> sql.replaceFirst("^.*? from ([a-z0-9_]+).*", "$1"))
                    .collect(java.util.stream.Collectors.groupingBy(java.util.function.Function.identity(),
                            java.util.TreeMap::new, java.util.stream.Collectors.counting()));
            long locks = result.sql.selects().stream().filter(sql -> sql.contains(" for update")).count();
            System.out.printf("STOCKTAKE_FINAL_APPROVE_SQL lines=%d selects=%d updates=%d line_selects=%d"
                            + " line_by_id=%d line_id_only_locks=%d for_update=%d selects_by_table=%s%n",
                    count, result.sql.selects().size(), updates, lineReads.size(), byLineId, idOnlyLocks, locks, targets);
            System.out.printf("STOCKTAKE_FINAL_APPROVE_LINE_SQL lines=%d sequence=%s%n", count,
                    lineReads.stream().map(this::selectShape).toList());
        }
    }

    private boolean selectsOnlyIdForUpdate(String sql) {
        return sql.matches("^select [a-z0-9_]+\\.id from .* for update.*");
    }

    private String selectShape(String sql) {
        String table = sql.replaceFirst("^.*? from ([a-z0-9_]+).*", "$1");
        String where = sql.matches(".* where [a-z0-9_]+\\.id=\\?.*") ? "id" : "other";
        String mode = selectsOnlyIdForUpdate(sql) ? "id_only_lock" : sql.contains(" for update") ? "locking_read" : "read";
        return table + "/" + where + "/" + mode;
    }

    @Test
    void rejectsInvalidCompletionAndRollsBackEarlierCounts() throws Exception {
        var w = work(2, 70, 20, 10, 400, 250);
        var other = registerWork(w.balances, w.location);
        rejectUnchanged(login(readFixture().emptyLogin), completePath(w), countBody(w, 90, 100), 404);
        var cases = List.of("{}", "{\"lines\":null}", "{\"lines\":[]}", "{\"lines\":[null]}",
                "{\"lines\":[{\"countedQuantity\":90}]}", countBody(w, null, 100), countBody(w, -1, 100),
                countBody(w, 90),
                "{\"lines\":[{\"stocktakeLineId\":%d,\"countedQuantity\":90},{\"stocktakeLineId\":%d,\"countedQuantity\":90}]}"
                        .formatted(w.line(), w.line()),
                countBody(w, 90, 100).replace("\"stocktakeLineId\":" + w.lines.getLast(),
                        "\"stocktakeLineId\":" + other.lines.getLast()),
                countBody(w, 90, 100).replace("\"stocktakeLineId\":" + w.lines.getLast(),
                        "\"stocktakeLineId\":" + MISSING));
        for (String input : cases) rejectUnchanged(authorization, completePath(w), input, 400);
        for (RoleCode role : List.of(RoleCode.INBOUND_STAFF, RoleCode.OUTBOUND_STAFF, RoleCode.QUALITY_STAFF)) {
            rejectUnchanged(login(role), completePath(w), countBody(w, 90, 100), 403);
        }
        rejectUnchanged(null, completePath(w), countBody(w, 90, 100), 401);
        jdbc.update("update inventory_balance_tb set version=version+1 where id=?", w.balances.getLast());
        rejectUnchanged(authorization, completePath(w), countBody(w, 90, 100), 409);
    }

    @Test
    void approvesPartialDecreasesAndIncreasesAndReconcilesAllHistory() throws Exception {
        var w = work(3, 70, 20, 10, 500, 350);
        complete(w, 90, 110, 100);
        String inventory = login(RoleCode.INVENTORY_STAFF);
        UUID requestId = UUID.randomUUID();
        var first = approval(w, w.line(), -5, requestId);
        for (RoleCode role : List.of(RoleCode.INVENTORY_STAFF, RoleCode.INBOUND_STAFF,
                RoleCode.OUTBOUND_STAFF, RoleCode.QUALITY_STAFF)) {
            rejectUnchanged(login(role), ADJUST, json.writeValueAsString(first), 403);
        }
        rejectUnchanged(null, ADJUST, json.writeValueAsString(first), 401);
        approveAndCheck(w, 0, first, -5, -5, 65, 345, "COMPLETED");
        rejectUnchanged(authorization, ADJUST, json.writeValueAsString(first), 409);
        rejectUnchanged(authorization, ADJUST, json.writeValueAsString(approval(w, w.line(), -2, requestId)), 409);
        rejectUnchanged(authorization, ADJUST, json.writeValueAsString(approval(w, w.lines.get(1), 3, requestId)), 409);
        approveAndCheck(w, 0, approval(w, w.line(), -5, UUID.randomUUID()), -10, 0, 60, 340, "COMPLETED");
        approveAndCheck(w, 1, approval(w, w.lines.get(1), 3, UUID.randomUUID()), 3, 7, 73, 343, "COMPLETED");
        approveAndCheck(w, 1, approval(w, w.lines.get(1), 7, UUID.randomUUID()), 10, 0, 80, 350, "ADJUSTED");
        rejectUnchanged(authorization, completePath(w), countBody(w, 90, 110, 100), 409);
        rejectUnchanged(authorization, ADJUST, json.writeValueAsString(approval(w, w.line(), -1, UUID.randomUUID())), 409);
        var equal = work(1, 70, 20, 10, 300, 150);
        complete(equal, 100);
        rejectUnchanged(authorization, completePath(equal), countBody(equal, 100), 409);
        rejectUnchanged(authorization, ADJUST,
                json.writeValueAsString(approval(equal, equal.line(), 1, UUID.randomUUID())), 409);
        assertThat(fetch(inventory, PATH + "/" + equal.id, 200).get("status").asString()).isEqualTo("COMPLETED");
    }

    private void approveAndCheck(Work w, int index, Map<String, Object> body, int adjusted, int remaining,
                                 int available, int used, String state) throws Exception {
        var result = postJson(authorization, ADJUST, json.writeValueAsString(body));
        assertThat(result.status).as("approval %s", result.body.path("code").asString()).isEqualTo(201);
        long id = result.id(), line = w.lines.get(index), balance = w.balances.get(index);
        int delta = (int) body.get("quantityDelta");
        long approver = jdbc.queryForObject("select id from user_tb where login_id=?", Long.class, logins.get(RoleCode.ORG_ADMIN));
        assertThat(result.body.get("data")).isEqualTo(json.readTree(json.writeValueAsString(Map.ofEntries(
                Map.entry("id", id), Map.entry("stocktakeId", w.id), Map.entry("stocktakeLineId", line),
                Map.entry("inventoryBalanceId", balance), Map.entry("quantityDelta", delta),
                Map.entry("adjustedQuantity", adjusted), Map.entry("remainingQuantity", remaining),
                Map.entry("reasonType", body.get("reasonType")), Map.entry("reason", body.get("reason").toString().strip()),
                Map.entry("approverId", approver), Map.entry("status", state)))));
        assertThat(jdbc.queryForObject("select count(*) from inventory_adjustment_tb where id=? and request_id=? and approver_id=?",
                Long.class, id, body.get("requestId"), approver)).isOne();
        assertThat(jdbc.queryForObject("""
                select count(*) from inventory_transaction_tb where type='ADJUSTMENT' and available_delta=?
                and allocated_delta=0 and quarantined_delta=0 and reference_type='INVENTORY_ADJUSTMENT'
                and reference_id=? and created_by=? and inventory_balance_id=?
                """, Long.class, delta, id, approver, balance)).isOne();
        var audit = jdbc.queryForList("""
                select change_summary from audit_log_tb where action='INVENTORY_ADJUSTMENT'
                and target_type='INVENTORY_ADJUSTMENT' and target_id=? and user_id=? and organization_id=?
                """, String.class, id, approver, fixture.org);
        assertThat(audit).singleElement().satisfies(s -> assertThat(s).contains(": " + line + ",", ": " + delta));
        assertThat(jdbc.queryForObject("select sum(quantity_delta) from inventory_adjustment_tb where stocktake_line_id=?",
                Integer.class, line)).isEqualTo(adjusted);
        assertThat(jdbc.queryForObject("""
                select sum(t.available_delta) from inventory_transaction_tb t join inventory_adjustment_tb a
                   on a.id=t.reference_id and t.reference_type='INVENTORY_ADJUSTMENT' where a.stocktake_line_id=?
                """, Integer.class, line)).isEqualTo(adjusted);
        assertThat(jdbc.queryForObject("select used_capacity from storage_location where id=?", Integer.class, w.location))
                .isEqualTo(used);
        assertThat(jdbc.queryForObject("""
                select count(*) from stocktake_line_tb l join inventory_balance_tb b on b.id=l.inventory_balance_id
                where l.id=? and balance_version=7 and expected_balance_version=b.version and b.version>7
                  and available_quantity=? and allocated_quantity=20 and quarantined_quantity=10
                """, Long.class, line, available)).isOne();
    }


    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"A", "B", "C", "D", "E", "F", "J"})
    @EnabledIfEnvironmentVariable(named = "STOCKTAKE_MYSQL_TEST_PORT", matches = ".+")
    void racesIndependentMysqlHttpRequests(String scenario) throws Exception {
        repeatMysql(scenario, () -> raceIteration(scenario));
    }

    private void repeatMysql(String scenario, CheckedScenario iteration) {
        assertThat(jdbc.queryForObject("select @@transaction_isolation", String.class)).isEqualTo("REPEATABLE-READ");
        var failures = new ArrayList<String>();
        for (int i = 0; i < 10; i++) {
            try {
                iteration.run();
            } catch (AssertionError | Exception e) {
                failures.add("iteration " + (i + 1) + ": " + e.getClass().getSimpleName() + " " + e.getMessage());
            }
        }
        System.out.printf("STOCKTAKE_FINAL_RACE %s passed=%d attempted=10%n", scenario, 10 - failures.size());
        assertThat(failures).isEmpty();
    }

    @FunctionalInterface
    private interface CheckedScenario {
        void run() throws Exception;
    }

    private void raceIteration(String scenario) throws Exception {
        boolean capacity = scenario.equals("E");
        boolean sameHeader = !scenario.equals("E") && !scenario.equals("F");
        var first = work(capacity || scenario.equals("J") ? 2 : 1, 70, 20, 10, 205, 200);
        var second = switch (scenario) {
            case "E" -> registerWork(List.of(first.balances.getLast()), first.location);
            case "F" -> registerWork(first.balances, first.location);
            default -> first;
        };
        if (capacity) {
            first = registerWork(List.of(first.balance()), first.location);
        }
        if (scenario.equals("A")) {
            var before = snapshot();
            var responses = race("stocktake_tb", first.id, completePath(first), countBody(first, 90),
                    completePath(first), countBody(first, 90));
            assertThat(responses).extracting(Response::status).containsExactlyInAnyOrder(200, 409);
            assertThat(snapshot()).isEqualTo(before);
            assertQuantity(fetch(authorization, PATH + "/" + first.id, 200).get("lines").get(0), 90, 0, -10);
            return;
        }
        if (scenario.equals("J")) complete(first, 90, 90);
        else complete(first, capacity ? 104 : 90);
        if (!sameHeader) complete(second, capacity ? 104 : 90);
        int delta = switch (scenario) {
            case "D" -> -7;
            case "E" -> 4;
            case "J" -> -10;
            default -> -5;
        };
        UUID requestId = UUID.randomUUID();
        UUID secondId = scenario.equals("B") ? requestId : UUID.randomUUID();
        long secondLine = scenario.equals("J") ? first.lines.getLast() : second.line();
        long beforeAdjustment = rowCount("inventory_adjustment_tb");
        long beforeLedger = rowCount("inventory_transaction_tb");
        long beforeAudit = rowCount("audit_log_tb");
        var responses = race(sameHeader ? "stocktake_tb" : "storage_location", sameHeader ? first.id : first.location,
                ADJUST, json.writeValueAsString(approval(first, first.line(), delta, requestId)),
                ADJUST, json.writeValueAsString(approval(second, secondLine, delta, secondId)));
        long adjustmentDelta = rowCount("inventory_adjustment_tb") - beforeAdjustment;
        long ledgerDelta = rowCount("inventory_transaction_tb") - beforeLedger;
        long auditDelta = rowCount("audit_log_tb") - beforeAudit;
        int used = jdbc.queryForObject("select used_capacity from storage_location where id=?", Integer.class,
                first.location);
        var balances = scenario.equals("E") ? List.of(first.balance(), second.balance()) : first.balances;
        int available = balances.stream().mapToInt(id -> jdbc.queryForObject(
                "select available_quantity from inventory_balance_tb where id=?", Integer.class, id)).sum();
        if (capacity) {
            System.out.printf("STOCKTAKE_FINAL_CAPACITY max=205 used_before=200 used_after=%d available_delta=%d adjustments=%d ledger=%d audit=%d%n",
                    used, available - 140, adjustmentDelta, ledgerDelta, auditDelta);
        }
        boolean both = scenario.equals("C") || scenario.equals("J");
        assertThat(responses).extracting(Response::status).containsExactlyInAnyOrder(201, both ? 201 : 409);
        if (capacity) {
            var workByRequest = List.of(first, second);
            var requestIds = List.of(requestId, secondId);
            for (int i = 0; i < responses.size(); i++) {
                var work = workByRequest.get(i);
                boolean accepted = responses.get(i).status == 201;
                var detail = fetch(authorization, PATH + "/" + work.id, 200);
                assertThat(detail.path("status").asString()).isEqualTo(accepted ? "ADJUSTED" : "COMPLETED");
                assertQuantity(detail.path("lines").get(0), 104, accepted ? 4 : 0, accepted ? 0 : 4);
                assertBalance(work.balance(), accepted ? 74 : 70, accepted ? 8 : 7);
                assertThat(jdbc.queryForObject("select count(*) from inventory_adjustment_tb where request_id=?",
                        Long.class, requestIds.get(i).toString())).isEqualTo(accepted ? 1L : 0L);
                if (!accepted) assertThat(responses.get(i).body.path("code").asString()).isEqualTo("INVALID_STATE");
            }
        }
        int persisted = both ? 2 : 1;
        assertThat(adjustmentDelta).isEqualTo(persisted);
        assertThat(ledgerDelta).isEqualTo(persisted);
        assertThat(auditDelta).isEqualTo(persisted);
        assertThat(used).isEqualTo(200 + persisted * delta);
        assertThat(available).isEqualTo(balances.size() * 70 + persisted * delta);
        if (both) assertThat(fetch(authorization, PATH + "/" + first.id, 200).get("status").asString())
                .isEqualTo("ADJUSTED");
        if (scenario.equals("D")) assertQuantity(fetch(authorization, PATH + "/" + first.id, 200)
                .get("lines").get(0), 90, -7, -3);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"200,5,201", "200,6,409", "5,-5,201", "5,-6,409"})
    void capacityBoundariesUseThePersistedLocationAmount(int initial, int delta, int status) throws Exception {
        var w = work(1, 70, 20, 10, 205, initial);
        complete(w, 100 + delta);
        var body = approval(w, w.line(), delta, UUID.randomUUID());
        if (status == 201) {
            approveAndCheck(w, 0, body, delta, 0, 70 + delta, initial + delta, "ADJUSTED");
        } else {
            var before = finalState();
            var actual = postJson(authorization, ADJUST, json.writeValueAsString(body));
            assertThat(actual.status).isEqualTo(status);
            assertThat(actual.body.path("code").asString()).isEqualTo("INVALID_STATE");
            assertThat(finalState()).isEqualTo(before);
        }
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"4,4", "-4,-4", "4,-4"})
    @EnabledIfEnvironmentVariable(named = "STOCKTAKE_MYSQL_TEST_PORT", matches = ".+")
    void differentLotsApplyBothCapacityDeltas(int firstDelta, int secondDelta) throws Exception {
        repeatMysql("E capacity " + firstDelta + "/" + secondDelta, () -> {
            var pair = work(2, 100, 0, 0, 250, 200);
            var first = registerWork(List.of(pair.balance()), pair.location);
            var second = registerWork(List.of(pair.balances.getLast()), pair.location);
            complete(first, 100 + firstDelta);
            complete(second, 100 + secondDelta);
            var before = historyCounts();
            var responses = race("storage_location", pair.location,
                    ADJUST, json.writeValueAsString(approval(first, first.line(), firstDelta, UUID.randomUUID())),
                    ADJUST, json.writeValueAsString(approval(second, second.line(), secondDelta, UUID.randomUUID())));
            assertThat(responses).extracting(Response::status).containsExactly(201, 201);
            assertBalance(first.balance(), 100 + firstDelta, 8);
            assertBalance(second.balance(), 100 + secondDelta, 8);
            assertLocationUsed(pair.location, 200 + firstDelta + secondDelta);
            assertHistoryIncrease(before, 2, 2, 2);
        });
    }

    @Test
    void flushingADirtyLocationPreservesTheAtomicCapacityUpdate() throws Exception {
        var w = work(1, 100, 0, 0, 205, 200);
        complete(w, 104);
        String code = UUID.randomUUID().toString().substring(0, 12);
        var request = adjustmentRequest(w, w.line(), 4);
        long approver = adminId();
        tx.executeWithoutResult(s -> {
            var location = em.find(StorageLocation.class, w.location);
            adjustmentService.addAdjustment(fixture.org, approver, request);
            assertThat(location.getUsedCapacity()).isEqualTo(204);
            location.changeCode(code);
            em.flush();
        });
        assertLocationUsed(w.location, 204);
        assertThat(jdbc.queryForObject("select code from storage_location where id=?", String.class, w.location))
                .isEqualTo(code);
        assertBalance(w.balance(), 104, 8);
    }

    private void assertLocationUsed(long id, int expected) {
        assertThat(jdbc.queryForObject("select used_capacity from storage_location where id=?", Integer.class, id))
                .isEqualTo(expected);
    }

    private List<Long> historyCounts() {
        return List.of(rowCount("inventory_adjustment_tb"), rowCount("inventory_transaction_tb"), rowCount("audit_log_tb"));
    }

    private void assertHistoryIncrease(List<Long> before, int approvals, int ledger, int audit) {
        assertThat(historyCounts()).containsExactly(before.get(0) + approvals, before.get(1) + ledger, before.get(2) + audit);
    }

    private long rowCount(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Long.class);
    }

    private final java.net.http.HttpClient http = java.net.http.HttpClient.newHttpClient();

    private java.util.concurrent.CompletableFuture<java.net.http.HttpResponse<String>> sendHttp(String path, String body) {
        var request = java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(15)).header("Content-Type", "application/json")
                .header(HttpHeaders.AUTHORIZATION, authorization)
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body)).build();
        return http.sendAsync(request, java.net.http.HttpResponse.BodyHandlers.ofString());
    }

    private List<Response> race(String table, long id, String firstPath, String firstBody,
                                String secondPath, String secondBody) throws Exception {
        var workers = tx.execute(s -> {
            jdbc.queryForObject("select id from " + table + " where id=? for update", Long.class, id);
            var futures = List.of(sendHttp(firstPath, firstBody), sendHttp(secondPath, secondBody));
            awaitMysqlWaiters(table, 2);
            return futures;
        });
        var results = new ArrayList<Response>();
        for (var worker : workers) {
            var response = worker.get(15, java.util.concurrent.TimeUnit.SECONDS);
            results.add(new Response(response.statusCode(), json.readTree(response.body())));
        }
        System.out.println("STOCKTAKE_FINAL_LOCK table=" + table + " waiters=2 statuses="
                + results.stream().map(r -> r.status + "/" + r.body.path("code").asString("OK")).toList());
        return results;
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STOCKTAKE_MYSQL_TEST_PORT", matches = ".+")
    void rollsBackAfterFlushAndRetriesTheSameRequestInMysql() throws Exception {
        for (String table : List.of("inventory_adjustment_tb", "inventory_transaction_tb", "audit_log_tb")) {
            var w = work(1, 70, 20, 10, 300, 150);
            complete(w, 90);
            String body = json.writeValueAsString(approval(w, w.line(), -5, UUID.randomUUID()));
            jdbc.execute("create trigger stocktake_final_failure before insert on " + table
                    + " for each row signal sqlstate '23000' set message_text='fixture forced rollback'");
            try {
                rejectUnchanged(authorization, ADJUST, body, 409);
            } finally {
                jdbc.execute("drop trigger stocktake_final_failure");
            }
            assertThat(postJson(authorization, ADJUST, body).status).isEqualTo(201);
            System.out.println("STOCKTAKE_FINAL_ROLLBACK injected=" + table + " same_request_retry=201");
        }
    }


    @Test
    @EnabledIfEnvironmentVariable(named = "STOCKTAKE_FINAL_COLLECTION", matches = ".+")
    void completesAndApprovesOverPostman() throws Exception {
        var w = work(1, 70, 20, 10, 300, 150);
        var cmd = new ArrayList<>(List.of("postman", "collection", "run", System.getenv("STOCKTAKE_FINAL_COLLECTION"),
                "--ignore-redirects", "--no-report-events", "--timeout", "45000", "--timeout-request", "5000"));
        var vars = new LinkedHashMap<String, Object>();
        vars.put("port", port);
        vars.put("password", password);
        vars.put("ORG_ADMIN", logins.get(RoleCode.ORG_ADMIN));
        vars.put("INVENTORY_STAFF", logins.get(RoleCode.INVENTORY_STAFF));
        vars.put("warehouse", fixture.warehouse);
        vars.put("balance", w.balance());
        vars.put("first", UUID.randomUUID());
        vars.put("second", UUID.randomUUID());
        long adjustments = rowCount("inventory_adjustment_tb");
        long ledger = rowCount("inventory_transaction_tb");
        long audit = rowCount("audit_log_tb");
        System.out.println("STOCKTAKE_FINAL_POSTMAN");
        org.assertj.core.api.SoftAssertions.assertSoftly(checks -> {
            try {
                runPostman(cmd, vars);
            } catch (Exception e) {
                throw new IllegalStateException("Postman process could not run", e);
            } catch (AssertionError e) {
                checks.assertThat(true).as("Postman assertion failed; see sanitized request/assertion counts").isFalse();
            }
            checks.assertThat(rowCount("inventory_adjustment_tb") - adjustments).isEqualTo(2);
            checks.assertThat(rowCount("inventory_transaction_tb") - ledger).isEqualTo(2);
            checks.assertThat(rowCount("audit_log_tb") - audit).isEqualTo(2);
            checks.assertThat(jdbc.queryForObject("select available_quantity from inventory_balance_tb where id=?",
                    Integer.class, w.balance())).isEqualTo(60);
            checks.assertThat(jdbc.queryForObject("select used_capacity from storage_location where id=?",
                    Integer.class, w.location)).isEqualTo(140);
        });
    }


    @Autowired com.foodlogistics.inventory.domain.inventoryAdjustment.InventoryAdjustmentService adjustmentService;
    @Autowired com.foodlogistics.inventory.domain.inventoryBalance.InventoryChangeService inventoryChangeService;

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"G-1", "G-2", "G-3"})
    @EnabledIfEnvironmentVariable(named = "STOCKTAKE_MYSQL_TEST_PORT", matches = ".+")
    void mysqlConcurrentExternalChangeDuringCompletion(String scenario) throws Exception {
        repeatMysql(scenario, () -> {
            switch (scenario) {
                case "G-1" -> externalChangeDuringCompletion();
                case "G-2" -> completionLocksBeforeExternalChange();
                case "G-3" -> completionLocksSharedBalancesInIdOrder();
                default -> throw new IllegalArgumentException(scenario);
            }
        });
    }

    private void externalChangeDuringCompletion() throws Exception {
        var w = work(2, 70, 20, 10, 400, 250);
        long changedBalance = w.balances.getLast();
        var before = stocktakeRows();
        var pending = tx.execute(s -> {
            assertThat(changeBalance(changedBalance)).isOne();
            var request = sendHttp(completePath(w), countBody(w, 90, 90));
            awaitBalanceWaiters(changedBalance, 1);
            assertThat(request.isDone()).isFalse();
            return request;
        });
        var response = pending.get(15, TimeUnit.SECONDS);
        assertThat(response.statusCode()).isEqualTo(409);
        assertThat(json.readTree(response.body()).path("code").asString()).isEqualTo("CONFLICT");
        assertThat(stocktakeRows()).isEqualTo(before);
        var read = fetch(authorization, PATH + "/" + w.id, 200);
        assertThat(read.path("status").asString()).isEqualTo("IN_PROGRESS");
        assertThat(read.path("completedAt").isNull()).isTrue();
        read.path("lines").forEach(line -> assertQuantity(line, null, 0, null));
        assertBalance(changedBalance, 71, 8);
    }

    private int changeBalance(long id) {
        return jdbc.update("""
                update inventory_balance_tb set available_quantity=available_quantity+1, version=version+1
                where id=?
                """, id);
    }

    private void assertBalance(long id, int available, long version) {
        assertThat(jdbc.queryForObject("""
                select count(*) from inventory_balance_tb
                where id=? and available_quantity=? and version=?
                """, Long.class, id, available, version)).isOne();
    }

    private void completionLocksBeforeExternalChange() throws Exception {
        var w = work(1, 70, 20, 10, 300, 150);
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var completion = CompletableFuture.supplyAsync(() -> {
            SqlTrace.beforeExecute.set(sql -> {
                if (sql.startsWith("update stocktake_tb ")) {
                    locked.countDown();
                    awaitLatch(release);
                }
            });
            try {
                return postJson(authorization, completePath(w), countBody(w, 90));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            } finally {
                SqlTrace.beforeExecute.remove();
            }
        });
        CompletableFuture<Integer> external;
        try {
            awaitLatch(locked);
            external = CompletableFuture.supplyAsync(() -> tx.execute(s -> {
                int updated = changeBalance(w.balance());
                assertThat(jdbc.queryForObject("select status from stocktake_tb where id=?",
                        String.class, w.id)).isEqualTo("COMPLETED");
                return updated;
            }));
            awaitBalanceWaiters(w.balance(), 1);
            assertThat(external.isDone()).isFalse();
            assertBalance(w.balance(), 70, 7);
        } finally {
            release.countDown();
        }
        assertThat(completion.get(15, TimeUnit.SECONDS).status).isEqualTo(200);
        assertThat(external.get(15, TimeUnit.SECONDS)).isOne();
        assertBalance(w.balance(), 71, 8);
        rejectUnchanged(authorization, ADJUST, json.writeValueAsString(
                approval(w, w.line(), -5, UUID.randomUUID())), 409);
    }

    private void completionLocksSharedBalancesInIdOrder() throws Exception {
        var fixtureWork = work(3, 70, 20, 10, 500, 300);
        long low = fixtureWork.balance(), high = fixtureWork.balances.get(1), spare = fixtureWork.balances.getLast();
        var first = registerWork(List.of(low, high), fixtureWork.location);
        var second = registerWork(List.of(high, low), fixtureWork.location);
        var firstMapping = lineBalanceIds(first);
        var expectedOrder = firstMapping.reversed();
        long lowLine = jdbc.queryForObject("""
                select id from stocktake_line_tb where stocktake_id=? and inventory_balance_id=?
                """, Long.class, second.id, low);
        long highLine = jdbc.queryForObject("""
                select id from stocktake_line_tb where stocktake_id=? and inventory_balance_id=?
                """, Long.class, second.id, high);
        if (!lineBalanceIds(second).equals(expectedOrder)) {
            tx.executeWithoutResult(s -> {
                moveLine(lowLine, spare);
                moveLine(highLine, low);
                moveLine(lowLine, high);
            });
        }
        assertThat(lineBalanceIds(second)).containsExactlyElementsOf(expectedOrder);
        var firstBody = countBody(first, 90, 91);
        var secondBody = json.writeValueAsString(Map.of("lines", List.of(
                Map.of("stocktakeLineId", second.line(), "countedQuantity", 92),
                Map.of("stocktakeLineId", second.lines.getLast(), "countedQuantity", 93))));
        List<CompletableFuture<java.net.http.HttpResponse<String>>> pending;
        try (var highGate = jdbc.getDataSource().getConnection();
             var lowGate = jdbc.getDataSource().getConnection()) {
            lockBalance(highGate, high);
            lockBalance(lowGate, low);
            pending = List.of(sendHttp(completePath(first), firstBody), sendHttp(completePath(second), secondBody));
            awaitBalanceWaiters(low, 2);
            assertThat(balanceWaiters(high)).isZero();
            lowGate.commit();
            awaitBalanceWaiters(high, 1);
            awaitBalanceWaiters(low, 1);
            assertThat(pending).allMatch(future -> !future.isDone());
            highGate.commit();
        }
        for (int i = 0; i < pending.size(); i++) {
            var response = pending.get(i).get(15, TimeUnit.SECONDS);
            var w = i == 0 ? first : second;
            assertThat(response.statusCode()).isEqualTo(200);
            var responseLines = json.readTree(response.body()).path("data").path("lines");
            var ids = new ArrayList<Long>();
            responseLines.forEach(line -> ids.add(line.path("stocktakeLineId").asLong()));
            assertThat(ids).containsExactlyElementsOf(w.lines);
            assertQuantity(responseLines.get(0), 90 + 2 * i, 0, -10 + 2 * i);
            assertQuantity(responseLines.get(1), 91 + 2 * i, 0, -9 + 2 * i);
            assertThat(fetch(authorization, PATH + "/" + w.id, 200).path("lines")).isEqualTo(responseLines);
        }
        assertBalance(low, 70, 7);
        assertBalance(high, 70, 7);
    }

    private List<Long> lineBalanceIds(Work w) {
        return jdbc.queryForList("""
                select inventory_balance_id from stocktake_line_tb where stocktake_id=? order by id
                """, Long.class, w.id);
    }

    private void moveLine(long line, long balance) {
        assertThat(jdbc.update("update stocktake_line_tb set inventory_balance_id=? where id=?", balance, line)).isOne();
    }

    private void lockBalance(Connection connection, long id) throws SQLException {
        connection.setAutoCommit(false);
        try (var sql = connection.prepareStatement("select id from inventory_balance_tb where id=? for update")) {
            sql.setQueryTimeout(5);
            sql.setLong(1, id);
            try (var rows = sql.executeQuery()) {
                assertThat(rows.next()).isTrue();
            }
        }
    }

    private long balanceWaiters(long id) {
        return jdbc.queryForObject("""
                select count(distinct w.requesting_thread_id) from performance_schema.data_lock_waits w
                join performance_schema.data_locks l on l.engine_lock_id=w.requesting_engine_lock_id
                where l.object_schema=database() and l.object_name='inventory_balance_tb'
                  and l.index_name='PRIMARY' and l.lock_data=?
                """, Long.class, Long.toString(id));
    }

    private void awaitBalanceWaiters(long id, int expected) {
        long deadline = System.nanoTime() + Duration.ofSeconds(4).toNanos();
        while (System.nanoTime() < deadline) {
            if (balanceWaiters(id) == expected) return;
            java.util.concurrent.locks.LockSupport.parkNanos(Duration.ofMillis(20).toNanos());
        }
        throw new AssertionError("Expected " + expected + " waiter(s) on balance " + id);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    @EnabledIfEnvironmentVariable(named = "STOCKTAKE_MYSQL_TEST_PORT", matches = ".+")
    void mysqlPutawayWinsQueuedAdjustmentOnTheSameLocationAndBalance(boolean differentLot) throws Exception {
        repeatMysql("H putaway_first different_lot=" + differentLot, () -> putawayWinsQueuedAdjustment(differentLot));
    }

    private void putawayWinsQueuedAdjustment(boolean differentLot) throws Exception {
        var fixtureWork = work(differentLot ? 2 : 1, 70, 20, 10, 300, 200);
        var w = differentLot ? registerWork(List.of(fixtureWork.balance()), fixtureWork.location) : fixtureWork;
        complete(w, 90);
        long putawayBalance = fixtureWork.balances.getLast();
        long approver = adminId();
        long lot = lotId(putawayBalance);
        var before = historyCounts();
        var worker = tx.execute(s -> {
            jdbc.queryForObject("select id from storage_location where id=? for update", Long.class, w.location);
            var pending = sendHttp(ADJUST, json.writeValueAsString(approval(w, w.line(), -5, UUID.randomUUID())));
            awaitMysqlWaiters("storage_location", 1);
            inventoryChangeService.putaway(fixture.org, lot, w.location, 1, putawayBalance, approver);
            return pending;
        });
        var response = worker.get(15, TimeUnit.SECONDS);
        assertThat(response.statusCode()).isEqualTo(differentLot ? 201 : 409);
        if (!differentLot) assertThat(json.readTree(response.body()).path("code").asString()).isEqualTo("CONFLICT");
        assertLocationUsed(w.location, differentLot ? 196 : 201);
        assertBalance(putawayBalance, 71, 8);
        if (differentLot) assertBalance(w.balance(), 65, 8);
        // 적치 감사 로그 1건 포함
        assertHistoryIncrease(before, differentLot ? 1 : 0, differentLot ? 2 : 1, differentLot ? 2 : 1);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    @EnabledIfEnvironmentVariable(named = "STOCKTAKE_MYSQL_TEST_PORT", matches = ".+")
    void mysqlAdjustmentWinsQueuedPutaway(boolean differentLot) throws Exception {
        repeatMysql("H adjustment_first different_lot=" + differentLot, () -> adjustmentWinsQueuedPutaway(differentLot));
    }

    private void adjustmentWinsQueuedPutaway(boolean differentLot) throws Exception {
        var fixtureWork = work(differentLot ? 2 : 1, 70, 20, 10, 300, 200);
        var w = differentLot ? registerWork(List.of(fixtureWork.balance()), fixtureWork.location) : fixtureWork;
        complete(w, 90);
        long putawayBalance = fixtureWork.balances.getLast();
        long lot = lotId(putawayBalance), approver = adminId();
        var before = historyCounts();
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        String body = json.writeValueAsString(approval(w, w.line(), -5, UUID.randomUUID()));
        var approval = CompletableFuture.supplyAsync(() -> {
            SqlTrace.beforeExecute.set(sql -> {
                if (sql.startsWith("insert into inventory_adjustment_tb ")) {
                    locked.countDown();
                    awaitLatch(release);
                }
            });
            try {
                return postJson(authorization, ADJUST, body);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            } finally {
                SqlTrace.beforeExecute.remove();
            }
        });
        CompletableFuture<Void> putaway;
        try {
            awaitLatch(locked);
            putaway = CompletableFuture.runAsync(() ->
                    inventoryChangeService.putaway(fixture.org, lot, w.location, 1, putawayBalance, approver));
            awaitMysqlWaiters("storage_location", 1);
            assertThat(putaway.isDone()).isFalse();
            assertLocationUsed(w.location, 200);
        } finally {
            release.countDown();
        }
        assertThat(approval.get(15, TimeUnit.SECONDS).status).isEqualTo(201);
        putaway.get(15, TimeUnit.SECONDS);
        assertLocationUsed(w.location, 196);
        assertBalance(w.balance(), differentLot ? 65 : 66, differentLot ? 8 : 9);
        if (differentLot) assertBalance(putawayBalance, 71, 8);
        // 적치 감사 로그 1건 포함
        assertHistoryIncrease(before, 1, 2, 2);
    }

    private long lotId(long balance) {
        return jdbc.queryForObject("select inventory_lot_id from inventory_balance_tb where id=?", Long.class, balance);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"balance", "location", "header_and_line", "all", "multiple_lines"})
    @EnabledIfEnvironmentVariable(named = "STOCKTAKE_MYSQL_TEST_PORT", matches = ".+")
    void mysqlPreloadedEntitiesPermitASecondValidPartialApproval(String preload) throws Exception {
        repeatMysql("I " + preload, () -> {
            boolean multiple = preload.equals("multiple_lines");
            var w = work(multiple ? 2 : 1, 100, 0, 0, 300, multiple ? 200 : 100);
            var initial = multiple ? new Integer[]{95, 95} : new Integer[]{90};
            complete(w, initial);
            var before = historyCounts();
            int secondIndex = multiple ? 1 : 0;
            var request = adjustmentRequest(w, w.lines.get(secondIndex), -5);
            long approver = adminId();
            String firstBody = json.writeValueAsString(approval(w, w.line(), -5, UUID.randomUUID()));
            var observedSql = new ArrayList<String>();
            com.foodlogistics.common.exception.ApiException rejection = null;
            try {
                tx.executeWithoutResult(s -> {
                    if (preload.equals("balance") || preload.equals("all") || multiple) {
                        w.balances.forEach(id -> em.find(InventoryBalance.class, id));
                    }
                    if (preload.equals("location") || preload.equals("all") || multiple) {
                        em.find(StorageLocation.class, w.location);
                    }
                    if (preload.equals("header_and_line") || preload.equals("all") || multiple) {
                        em.find(Stocktake.class, w.id);
                        w.lines.forEach(id -> em.find(StocktakeLine.class, id));
                    }
                    assertThat(sendHttp(ADJUST, firstBody).join().statusCode()).isEqualTo(201);
                    SqlTrace.statements.set(observedSql);
                    try {
                        assertThat(adjustmentService.addAdjustment(fixture.org, approver, request).getId()).isNotNull();
                    } finally {
                        SqlTrace.statements.remove();
                    }
                });
            } catch (com.foodlogistics.common.exception.ApiException e) {
                rejection = e;
            }
            var detail = fetch(authorization, PATH + "/" + w.id, 200);
            if (rejection != null || !detail.path("status").asString().equals("ADJUSTED")) {
                String result = rejection == null ? "returned_success" : rejection.getErrorCode().name()
                        + "/" + rejection.getStackTrace()[0].getMethodName();
                var persisted = jdbc.queryForList("""
                        select b.available_quantity, b.version, l.balance_version, l.expected_balance_version, l.adjusted_quantity
                        from stocktake_line_tb l join inventory_balance_tb b on b.id=l.inventory_balance_id
                        where l.stocktake_id=? order by l.id
                        """, w.id);
                var remaining = detail.path("lines").values().stream()
                        .map(line -> line.path("remainingQuantity").asInt()).toList();
                var after = historyCounts();
                var deltas = List.of(after.get(0) - before.get(0), after.get(1) - before.get(1), after.get(2) - before.get(2));
                System.out.printf("STOCKTAKE_FINAL_PRELOAD_STATE %s first_http=201 second=%s state=%s"
                                + " location=%d rows=%s remaining=%s history_delta=%s%n",
                        preload, result, detail.path("status").asString(), jdbc.queryForObject(
                                "select used_capacity from storage_location where id=?", Integer.class, w.location),
                        persisted, remaining, deltas);
                System.out.printf("STOCKTAKE_FINAL_PRELOAD_SQL %s sequence=%s%n", preload,
                        observedSql.stream().filter(sql -> sql.startsWith("select ")).map(this::selectShape).toList());
            }
            if (rejection != null) throw rejection;
            assertThat(detail.path("status").asString()).isEqualTo("ADJUSTED");
            for (int i = 0; i < w.lines.size(); i++) {
                int delta = multiple ? -5 : -10;
                assertQuantity(detail.path("lines").get(i), initial[i], delta, 0);
                assertBalance(w.balances.get(i), 100 + delta, multiple ? 8 : 9);
                assertThat(jdbc.queryForObject("""
                        select count(*) from stocktake_line_tb l join inventory_balance_tb b on b.id=l.inventory_balance_id
                        where l.id=? and l.balance_version=7 and l.expected_balance_version=b.version
                          and l.adjusted_quantity=?
                        """, Long.class, w.lines.get(i), delta)).isOne();
            }
            assertLocationUsed(w.location, multiple ? 190 : 90);
            assertHistoryIncrease(before, 2, 2, 2);
        });
    }

    private com.foodlogistics.inventory.domain.inventoryAdjustment.dto.InventoryAdjustmentRequest.AddAdjustment
            adjustmentRequest(Work w, long line, int delta) {
        return json.convertValue(approval(w, line, delta, UUID.randomUUID()),
                com.foodlogistics.inventory.domain.inventoryAdjustment.dto.InventoryAdjustmentRequest.AddAdjustment.class);
    }

    @Test
    void rollsBackAllThreeHistoriesInAnOuterTransaction() throws Exception {
        var w = work(1, 70, 20, 10, 300, 150);
        complete(w, 90);
        var before = finalState();
        var body = approval(w, w.line(), -5, UUID.randomUUID());
        var request = json.convertValue(body,
                com.foodlogistics.inventory.domain.inventoryAdjustment.dto.InventoryAdjustmentRequest.AddAdjustment.class);
        tx.executeWithoutResult(s -> {
            adjustmentService.addAdjustment(fixture.org, adminId(), request);
            em.flush();
            assertLocationUsed(w.location, 145);
            assertBalance(w.balance(), 65, 8);
            s.setRollbackOnly();
        });
        var afterRollback = tx.execute(s -> finalState());
        assertThat(afterRollback).isEqualTo(before);
        assertThat(postJson(authorization, ADJUST, json.writeValueAsString(body)).status).isEqualTo(201);
    }

    private long adminId() {
        return jdbc.queryForObject("select id from user_tb where login_id=?", Long.class, logins.get(RoleCode.ORG_ADMIN));
    }

    private void awaitLatch(java.util.concurrent.CountDownLatch latch) {
        try {
            assertThat(latch.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private void awaitMysqlWaiters(String table, int expected) {
        long deadline = System.nanoTime() + Duration.ofSeconds(4).toNanos();
        while (System.nanoTime() < deadline) {
            long waiters = jdbc.queryForObject("""
                    select count(distinct requesting_thread_id) from performance_schema.data_lock_waits w
                    join performance_schema.data_locks l on l.engine_lock_id=w.requesting_engine_lock_id
                    where l.object_schema=database() and l.object_name=?
                    """, Long.class, table);
            if (waiters >= expected) return;
            java.util.concurrent.locks.LockSupport.parkNanos(Duration.ofMillis(20).toNanos());
        }
        throw new AssertionError("Lock wait not observed for " + table + " with " + expected + " request(s)");
    }


    @Test
    @EnabledIfEnvironmentVariable(named = "STOCKTAKE_MYSQL_TEST_PORT", matches = ".+")
    void upgradesAllOriginalMigrationsAndPreservesLegacyAdjustmentRows() throws Exception {
        String schema = "wms_issue7_legacy_" + UUID.randomUUID().toString().substring(0, 8);
        jdbc.execute("create database " + schema);
        String url = "jdbc:mysql://127.0.0.1:" + System.getenv("STOCKTAKE_MYSQL_TEST_PORT")
                + "/" + schema + "?allowPublicKeyRetrieval=true&sslMode=DISABLED";
        var before = org.flywaydb.core.Flyway.configure().dataSource(url, "root", "")
                .target("20261223.2").load();
        var initial = before.migrate();
        assertThat(initial.migrationsExecuted).isEqualTo(30);
        assertThat(initial.targetSchemaVersion).isEqualTo("20261223.2");
        var w = work(1, 70, 20, 10, 300, 150);
        complete(w, 90);
        long lot = jdbc.queryForObject("select inventory_lot_id from inventory_balance_tb where id=?", Long.class, w.balance());
        long product = jdbc.queryForObject("select product_id from inventory_lot_tb where id=?", Long.class, lot);
        var sources = List.of(Map.entry("organization_tb", fixture.org), Map.entry("user_tb", adminId()),
                Map.entry("warehouse", fixture.warehouse), Map.entry("storage_location", w.location),
                Map.entry("product", product), Map.entry("inventory_lot_tb", lot),
                Map.entry("inventory_balance_tb", w.balance()), Map.entry("stocktake_tb", w.id),
                Map.entry("stocktake_line_tb", w.line()));
        for (var row : sources) {
            // 이전 스키마에 있는 컬럼만 복사
            String copied = jdbc.queryForList("select column_name from information_schema.columns"
                            + " where table_schema=? and table_name=? order by ordinal_position",
                    String.class, schema, row.getKey()).stream()
                    .map(column -> "`" + column + "`")
                    .collect(java.util.stream.Collectors.joining(","));
            jdbc.update("insert into " + schema + "." + row.getKey() + " (" + copied + ") select " + copied
                    + " from " + row.getKey() + " where id=?", row.getValue());
        }
        String table = schema + ".inventory_adjustment_tb";
        jdbc.update("insert into " + table + " (id,stocktake_line_id,quantity_delta,reason_type,reason,approver_id)"
                + " values (1,?,-3,'LOSS','legacy fixture',?), (2,?,-2,'LOSS','legacy fixture',?)",
                w.line(), adminId(), w.line(), adminId());
        String columns = "id,stocktake_line_id,quantity_delta,reason_type,reason,approver_id";
        var original = jdbc.queryForList("select " + columns + " from " + table + " order by id");
        var after = org.flywaydb.core.Flyway.configure().dataSource(url, "root", "")
                .target("20261223.3").load();
        var upgrade = after.migrate();
        assertThat(upgrade.migrationsExecuted).isOne();
        assertThat(upgrade.migrations).extracting(item -> item.version).containsExactly("20261223.3");
        after.validate();
        assertThat(jdbc.queryForList("select " + columns + " from " + table + " order by id")).isEqualTo(original);
        assertThat(jdbc.queryForList("select request_id from " + table + " order by id", String.class))
                .containsExactly("legacy-1", "legacy-2");
        assertThat(after.migrate().migrationsExecuted).isZero();
        System.out.printf("STOCKTAKE_FINAL_FLYWAY before=%d upgrade=1 legacy_preserved=2 restart=0%n",
                initial.migrationsExecuted);
    }

    @Test
    void rejectsAdjustmentEdgesAndPreservesAllTables() throws Exception {
        var w = work(1, 70, 20, 10, 150, 150);
        String valid = json.writeValueAsString(approval(w, w.line(), -5, UUID.randomUUID()));
        rejectUnchanged(authorization, ADJUST, valid, 409);
        complete(w, 90);
        for (var entry : Map.of("quantityDelta", List.of((Object) 0, 5, Integer.MAX_VALUE),
                "reasonType", List.of((Object) "NOT_A_REASON"),
                "reason", List.of((Object) " ", "x".repeat(256)),
                "requestId", List.of((Object) "not-uuid")).entrySet()) {
            for (Object value : entry.getValue()) {
                var invalid = approval(w, w.line(), -5, UUID.randomUUID());
                invalid.put(entry.getKey(), value);
                rejectUnchanged(authorization, ADJUST, json.writeValueAsString(invalid), 400);
            }
        }
        for (String field : List.of("quantityDelta", "reasonType", "reason", "requestId")) {
            var invalid = approval(w, w.line(), -5, UUID.randomUUID());
            invalid.put(field, null);
            rejectUnchanged(authorization, ADJUST, json.writeValueAsString(invalid), 400);
        }
        for (int delta : List.of(Integer.MIN_VALUE, -11)) {
            rejectUnchanged(authorization, ADJUST,
                    json.writeValueAsString(approval(w, w.line(), delta, UUID.randomUUID())), 409);
        }
        var other = registerWork(w.balances, w.location);
        var outsider = readFixture().emptyLogin;
        rejectUnchanged(login(outsider), ADJUST, valid, 404);
        long foreignApprover = jdbc.queryForObject("select id from user_tb where login_id=?", Long.class, outsider);
        var beforeForeign = finalState();
        var approvalRequest = json.readValue(valid,
                com.foodlogistics.inventory.domain.inventoryAdjustment.dto.InventoryAdjustmentRequest.AddAdjustment.class);
        assertThatThrownBy(() -> adjustmentService.addAdjustment(fixture.org, foreignApprover, approvalRequest))
                .isInstanceOfSatisfying(com.foodlogistics.common.exception.ApiException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(com.foodlogistics.common.exception.ErrorCode.NOT_FOUND));
        assertThat(finalState()).isEqualTo(beforeForeign);
        rejectUnchanged(authorization, ADJUST,
                json.writeValueAsString(approval(w, other.line(), -5, UUID.randomUUID())), 404);
        rejectUnchanged(authorization, ADJUST,
                json.writeValueAsString(approval(w, MISSING, -5, UUID.randomUUID())), 404);
        var missingHeader = approval(w, w.line(), -5, UUID.randomUUID());
        missingHeader.put("stocktakeId", MISSING);
        rejectUnchanged(authorization, ADJUST, json.writeValueAsString(missingHeader), 404);
        for (String table : List.of("warehouse", "storage_location")) {
            long id = table.equals("warehouse") ? fixture.warehouse : w.location;
            try {
                for (String state : List.of("INACTIVE", "DELETED")) {
                    jdbc.update("update " + table + " set status=? where id=?", state, id);
                    rejectUnchanged(authorization, ADJUST, valid, 409);
                }
            } finally {
                jdbc.update("update " + table + " set status='ACTIVE' where id=?", id);
            }
        }
        var reasonBoundary = approval(w, w.line(), -5, UUID.randomUUID());
        reasonBoundary.put("reason", "x".repeat(255));
        approveAndCheck(w, 0, reasonBoundary, -5, -5, 65, 145, "COMPLETED");
        jdbc.update("update inventory_balance_tb set version=version+1 where id=?", w.balance());
        rejectUnchanged(authorization, ADJUST, valid, 409);

        var capacity = work(1, 70, 20, 10, 100, 100);
        complete(capacity, 105);
        rejectUnchanged(authorization, ADJUST,
                json.writeValueAsString(approval(capacity, capacity.line(), 5, UUID.randomUUID())), 409);
        var used = work(1, 70, 20, 10, 100, 2);
        complete(used, 90);
        rejectUnchanged(authorization, ADJUST, json.writeValueAsString(approval(used, used.line(), -5, UUID.randomUUID())), 409);
        var available = work(1, 2, 88, 10, 200, 150);
        complete(available, 90);
        rejectUnchanged(authorization, ADJUST,
                json.writeValueAsString(approval(available, available.line(), -5, UUID.randomUUID())), 409);
        var crossed = work(1, 70, 20, 10, 300, 150);
        complete(crossed, 90);
        long wrongLocation = jdbc.queryForObject("select storage_location_id from inventory_balance_tb where id=?",
                Long.class, fixture.otherBalance);
        long foreignLot = jdbc.queryForObject("select inventory_lot_id from inventory_balance_tb where id=?",
                Long.class, fixture.foreignBalance);
        String crossedBody = json.writeValueAsString(approval(crossed, crossed.line(), -5, UUID.randomUUID()));
        jdbc.update("update inventory_balance_tb set storage_location_id=? where id=?", wrongLocation, crossed.balance());
        rejectUnchanged(authorization, ADJUST, crossedBody, 404);
        jdbc.update("update inventory_balance_tb set storage_location_id=?, inventory_lot_id=? where id=?",
                crossed.location, foreignLot, crossed.balance());
        rejectUnchanged(authorization, ADJUST, crossedBody, 404);
    }


    @Test
    void approvesPositiveAndNegativeRepresentableIntegerLimits() throws Exception {
        for (int delta : List.of(Integer.MAX_VALUE, -Integer.MAX_VALUE)) {
            int before = delta > 0 ? 0 : Integer.MAX_VALUE;
            int counted = delta > 0 ? Integer.MAX_VALUE : 0;
            var w = work(1, before, 0, 0, Integer.MAX_VALUE, before);
            complete(w, counted);
            var result = postJson(authorization, ADJUST,
                    json.writeValueAsString(approval(w, w.line(), delta, UUID.randomUUID())));
            assertThat(result.status).as("int limit delta %d (%s)", delta, result.body.path("code").asString()).isEqualTo(201);
            assertThat(result.body.get("data").get("remainingQuantity").asInt()).isZero();
            assertThat(jdbc.queryForObject("select available_quantity from inventory_balance_tb where id=?",
                    Integer.class, w.balance())).isEqualTo(counted);
            assertThat(jdbc.queryForObject("select used_capacity from storage_location where id=?",
                    Integer.class, w.location)).isEqualTo(counted);
        }
    }


    @Test
    @EnabledIfEnvironmentVariable(named = "STOCKTAKE_MYSQL_TEST_PORT", matches = ".+")
    void mysqlLocksNonTargetLineAndRollsBackFlushUpdates() throws Exception {
        var w = work(2, 70, 20, 10, 400, 250);
        complete(w, 110, 100);
        var body = json.writeValueAsString(approval(w, w.line(), 3, UUID.randomUUID()));
        var failures = new ArrayList<Integer>();
        for (String table : List.of("inventory_balance_tb", "storage_location")) {
            jdbc.execute("create trigger stocktake_final_failure before update on " + table
                    + " for each row signal sqlstate '23000' set message_text='fixture update rejection'");
            try {
                var before = finalState();
                var captured = trace(() -> postJson(authorization, ADJUST, body));
                var result = captured.response;
                if (table.equals("inventory_balance_tb")) {
                    var updates = captured.sql.statements.stream().filter(sql -> sql.startsWith("update ")).toList();
                    assertThat(updates.get(0)).startsWith("update storage_location ");
                    assertThat(updates.get(1)).startsWith("update inventory_balance_tb ");
                }
                var afterRollback = tx.execute(s -> finalState());
                assertThat(afterRollback).isEqualTo(before);
                failures.add(result.status);
                System.out.printf("STOCKTAKE_FINAL_ROLLBACK update_rejected=%s status=%d code=%s unchanged=true%n",
                        table, result.status, result.body.path("code").asString());
            } finally {
                jdbc.execute("drop trigger stocktake_final_failure");
            }
        }
        var request = tx.execute(s -> {
            jdbc.queryForObject("select id from stocktake_line_tb where id=? for update", Long.class, w.lines.getLast());
            var pending = sendHttp(ADJUST, body);
            awaitMysqlWaiters("stocktake_line_tb", 1);
            assertThat(pending.isDone()).isFalse();
            return pending;
        });
        assertThat(request.get(15, java.util.concurrent.TimeUnit.SECONDS).statusCode()).isEqualTo(201);
        assertThat(jdbc.queryForObject("select used_capacity from storage_location where id=?", Integer.class,
                w.location)).isEqualTo(253);
        System.out.println("STOCKTAKE_FINAL_LOCK_SCOPE non_target_detail_wait=true");
        assertThat(failures).as("SQLSTATE 23000 results after rollback").containsOnly(409);
    }

    private String login(RoleCode role) throws Exception {
        return login(logins.get(role));
    }

    private String login(String loginId) throws Exception {
        var result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("loginId", loginId, "password", password))))
                .andReturn().getResponse();
        assertThat(result.getStatus()).isEqualTo(200);
        return result.getHeader(HttpHeaders.AUTHORIZATION);
    }

    private Response submit(String token, String body) throws Exception {
        var request = post(PATH).contentType(MediaType.APPLICATION_JSON).content(body);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, token);
        }
        var result = mvc.perform(request).andReturn().getResponse();
        return new Response(result.getStatus(), json.readTree(result.getContentAsByteArray()));
    }

    private String request(long warehouse, List<Long> ids) {
        return json.writeValueAsString(Map.of("warehouseId", warehouse, "inventoryBalanceIds", ids));
    }

    private Warehouse warehouse(Organization org, String code, String name, InventoryStatus status) {
        return persist(Warehouse.builder().organization(org).code(code).name(name).status(status).build());
    }

    private StorageLocation location(Warehouse warehouse, String code, int used) {
        return persist(StorageLocation.builder().warehouse(warehouse).code(code)
                .storageType(StorageType.AMBIENT).capacity(Integer.MAX_VALUE).usedCapacity(used).build());
    }

    private long balance(Organization org, String code, StorageLocation location, int available, int allocated,
                         int quarantined, long version) {
        var product = persist(Product.builder().organization(org).sku(code).name(code)
                .storageType(StorageType.AMBIENT).build());
        var date = LocalDate.now();
        var lot = persist(new InventoryLot(product, code, date, date.plusMonths(1)));
        var balance = persist(InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build());
        jdbc.update("""
                update inventory_balance_tb
                set available_quantity=?, allocated_quantity=?, quarantined_quantity=?, version=? where id=?
                """, available, allocated, quarantined, version, balance.getId());
        return balance.getId();
    }

    private <T> T persist(T entity) {
        em.persist(entity);
        return entity;
    }

    private Counts counts() {
        return new Counts(jdbc.queryForObject("select count(*) from stocktake_tb", Long.class),
                jdbc.queryForObject("select count(*) from stocktake_line_tb", Long.class));
    }

    private List<List<Map<String, Object>>> stocktakeRows() {
        return List.of(jdbc.queryForList("select * from stocktake_tb order by id"),
                jdbc.queryForList("select * from stocktake_line_tb order by id"),
                jdbc.queryForList("select * from inventory_adjustment_tb order by id"));
    }

    private Snapshot snapshot() {
        return new Snapshot(
                jdbc.queryForList("select * from inventory_balance_tb order by id"),
                jdbc.queryForList("select id, used_capacity from storage_location order by id"),
                jdbc.queryForList("select * from inventory_transaction_tb order by id"));
    }

    private Recorded trace(CheckedRequest request) throws Exception {
        var sql = new ArrayList<String>();
        SqlTrace.statements.set(sql);
        try {
            return new Recorded(request.go(), new Statements(sql));
        } finally {
            SqlTrace.statements.remove();
        }
    }

    public static class SqlTrace implements StatementInspector {
        private static final ThreadLocal<List<String>> statements = new ThreadLocal<>();
        private static final ThreadLocal<java.util.function.Consumer<String>> beforeExecute = new ThreadLocal<>();

        @Override
        public String inspect(String sql) {
            Issue161MysqlRace.inspect(sql);
            var hook = beforeExecute.get();
            if (hook != null) hook.accept(sql.toLowerCase(Locale.ROOT).strip());
            var collected = statements.get();
            if (collected != null) {
                collected.add(sql.toLowerCase(Locale.ROOT).strip());
            }
            return sql;
        }
    }

    private record Statements(List<String> statements) {
        List<String> selects() {
            return statements.stream().filter(sql -> sql.startsWith("select ")).toList();
        }

        long selectsFrom(String table) {
            return selects().stream().filter(sql -> sql.contains(" from " + table + " ")).count();
        }

        long insertsInto(String table) {
            return statements.stream().filter(sql -> sql.startsWith("insert into " + table + " ")).count();
        }
    }

    private interface CheckedRequest {
        Response go() throws Exception;
    }

    private record Recorded(Response response, Statements sql) {}

    private record Response(int status, JsonNode body) {
        long id() { return body.get("data").get("id").asLong(); }
    }

    private record Counts(long headers, long lines) {
        Counts plus(long headersAdded, long linesAdded) {
            return new Counts(headers + headersAdded, lines + linesAdded);
        }
    }

    private record Snapshot(List<Map<String, Object>> balances, List<Map<String, Object>> locations,
                            List<Map<String, Object>> history) {}

    private record Fixture(long org, long foreignOrg, long warehouse, long foreignWarehouse,
                           long deletedWarehouse, long inactiveWarehouse, List<Long> balances,
                           long otherBalance, long foreignBalance, long maxBalance, long overflowBalance) {}

    private enum RegistrationSize {
        SINGLE(1), MULTIPLE(4);

        final int count;
        RegistrationSize(int count) { this.count = count; }
    }

    private enum Rejection {
        WAREHOUSE_MISSING(400), WAREHOUSE_NEGATIVE(400), WAREHOUSE_ZERO(400),
        BALANCES_MISSING(400), BALANCES_EMPTY(400), BALANCE_NULL(400),
        BALANCE_NEGATIVE(400), BALANCE_ZERO(400), DUPLICATE(400, "INVALID_REQUEST"),
        WAREHOUSE_UNKNOWN(404), BALANCE_UNKNOWN(404), WAREHOUSE_DELETED(404),
        WAREHOUSE_INACTIVE(409), FOREIGN_WAREHOUSE(404), FOREIGN_BALANCE(404),
        OTHER_WAREHOUSE_BALANCE(404), MIXED_MISSING(404), MIXED_FOREIGN(404), MIXED_WAREHOUSE(404), GUEST(401);

        final int status;
        final String code;

        Rejection(int status) {
            this(status, switch (status) {
                case 400 -> "VALIDATION_FAILED";
                case 401 -> "UNAUTHORIZED";
                case 404 -> "NOT_FOUND";
                case 409 -> "INVALID_STATE";
                default -> throw new IllegalArgumentException("Unexpected status " + status);
            });
        }

        Rejection(int status, String code) {
            this.status = status;
            this.code = code;
        }
    }
}
