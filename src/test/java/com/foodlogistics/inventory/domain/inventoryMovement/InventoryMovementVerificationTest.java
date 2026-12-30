package com.foodlogistics.inventory.domain.inventoryMovement;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.RoleCode;
import com.foodlogistics.account.user.RoleRepository;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRole;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryChangeService;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.subscription.billing.BillingKey;
import com.foodlogistics.subscription.billing.Subscription;
import com.foodlogistics.subscription.plan.SubscriptionPlan;
import jakarta.persistence.EntityManager;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "spring.jpa.open-in-view=false",
        "spring.jpa.properties.hibernate.session_factory.statement_inspector="
                + "com.foodlogistics.inventory.domain.inventoryMovement.InventoryMovementVerificationTest$MovementLocks"
})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class InventoryMovementVerificationTest {
    private static final String PATH = "/api/inventory/movements";
    private static final String ADMIN = "ORG_ADMIN";
    private static final String WORKER = "INVENTORY_STAFF";
    private static final String INBOUND = "INBOUND_STAFF";
    private static final String FOREIGN = "FOREIGN";
    private static final String NO_ROLE = "NO_ROLE";
    private static final String MYSQL_PORT = "MOVEMENT_MYSQL_TEST_PORT";

    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired RoleRepository roles;
    @Autowired ObjectMapper json;
    @Autowired MockMvc mvc;
    @Autowired InventoryMovementService movementService;
    @Autowired InventoryChangeService inventoryChangeService;
    @Autowired PlatformTransactionManager transactionManager;
    @LocalServerPort int port;

    private final Map<String, Account> accounts = new LinkedHashMap<>();
    private final Map<String, String> tokens = new LinkedHashMap<>();
    private long orgId;
    private long foreignOrgId;
    // Keep both sides of read-scope assertions independent of committed movement writes.
    private final Map<String, Account> readAccounts = new LinkedHashMap<>();
    private final Map<String, String> readTokens = new LinkedHashMap<>();
    private long readOrgId;
    private long readForeignOrgId;
    private String password;

    // Reuse the #7 standalone high-port database and actual login fixture pattern.
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String port = System.getenv(MYSQL_PORT);
        if (port != null && (!port.matches("[1-9][0-9]{4}") || Integer.parseInt(port) <= 33060
                || Integer.parseInt(port) > 65535)) {
            throw new IllegalArgumentException("Use the isolated MySQL fixture's high port");
        }
        boolean mysql = port != null;
        registry.add("spring.datasource.url", () -> mysql
                ? "jdbc:mysql://127.0.0.1:" + port + "/wms_issue29_test?allowPublicKeyRetrieval=true&sslMode=DISABLED"
                : "jdbc:h2:mem:movementVerification");
        registry.add("spring.datasource.driver-class-name", () -> mysql ? "com.mysql.cj.jdbc.Driver" : "org.h2.Driver");
        registry.add("spring.datasource.username", () -> mysql ? "root" : "sa");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.flyway.enabled", () -> mysql);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> mysql ? "validate" : "create-drop");
    }

    @BeforeAll
    void accountsAndSubscriptions() throws Exception {
        String suffix = tag();
        password = UUID.randomUUID().toString().replace("-", "");
        String encoded = encoder.encode(password);
        tx.executeWithoutResult(status -> {
            var local = persist(new Organization("Movement " + suffix));
            var foreign = persist(new Organization("Foreign movement " + suffix));
            var readLocal = persist(new Organization("Movement queries " + suffix));
            var readForeign = persist(new Organization("Foreign queries " + suffix));
            readOrgId = readLocal.getId();
            readForeignOrgId = readForeign.getId();
            orgId = local.getId();
            foreignOrgId = foreign.getId();
            var plan = persist(SubscriptionPlan.create("MV-" + suffix, "Fixture", BigDecimal.TEN, "KRW"));
            for (var org : List.of(local, foreign, readLocal, readForeign)) {
                var key = persist(BillingKey.create(org, "fixture-" + org.getId() + "-" + suffix, "Fixture"));
                var subscription = Subscription.create(org, plan, key);
                subscription.activate(LocalDateTime.now());
                persist(subscription);
            }
            createAccounts(accounts, local, foreign, encoded, suffix);
            createAccounts(readAccounts, readLocal, readForeign, encoded, tag());
        });
        loginAccounts(accounts, tokens);
        loginAccounts(readAccounts, readTokens);
    }

    private void createAccounts(Map<String, Account> group, Organization local, Organization foreign,
                                String encoded, String suffix) {
        for (RoleCode role : RoleCode.values()) {
            account(group, role.name(), role, local, encoded, suffix);
        }
        account(group, NO_ROLE, null, local, encoded, suffix);
        account(group, FOREIGN, RoleCode.ORG_ADMIN, foreign, encoded, suffix);
    }

    private void loginAccounts(Map<String, Account> group, Map<String, String> headers) throws Exception {
        for (var entry : group.entrySet()) {
            var login = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("loginId", entry.getValue().login, "password", password))))
                    .andReturn().getResponse();
            assertThat(login.getStatus()).as("fixture login for %s", entry.getKey()).isEqualTo(200);
            headers.put(entry.getKey(), login.getHeader(HttpHeaders.AUTHORIZATION));
            assertThat(headers.get(entry.getKey())).isNotBlank();
        }
    }

    private void account(Map<String, Account> group, String key, RoleCode role, Organization org,
                         String encoded, String suffix) {
        String login = "mv-" + group.size() + "-" + suffix;
        var user = persist(new User(null, login, encoded, "Movement fixture", org, UserStatus.ACTIVE));
        if (role != null) {
            persist(new UserRole(user, roles.findByRoleCode(role)));
        }
        group.put(key, new Account(user.getId(), login));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void persistsActorsTimestampsAndManualCancellation(boolean startFirst) throws Exception {
        var s = stock(orgId);
        var before = inventory();
        var requested = create(INBOUND, s);
        long id = requested.id();
        assertThat(row(id)).containsEntry("status", "REQUESTED");
        assertDbNulls(id, "started_by", "started_at", "completed_by", "completed_at",
                "cancelled_by", "cancelled_at", "cancel_reason");
        assertIds(requested.data(), s);
        assertThat(requested.data().get("reason").asString()).isEqualTo("Fixture movement");
        actorTime(requested, id, "requested", INBOUND);
        audit(id, event("REQUESTED", INBOUND));
        assertThat(inventory()).isEqualTo(before);

        Response started = null;
        if (startFirst) {
            started = transition(WORKER, id, "start");
            assertThat(started.status).isEqualTo(200);
            assertThat(started.data().get("status").asString()).isEqualTo("IN_PROGRESS");
            assertThat(row(id)).containsEntry("status", "IN_PROGRESS");
            assertIds(started.data(), s);
            actorTime(started, id, "started", WORKER);
            assertNulls(started.data(), "completedById", "completedAt", "cancelledById", "cancelledAt", "cancelReason");
            audit(id, event("REQUESTED", INBOUND), event("STARTED", WORKER));
            assertThat(inventory()).isEqualTo(before);
        }

        var cancelled = transition(ADMIN, id, "cancel");
        assertThat(cancelled.status).isEqualTo(200);
        assertIds(cancelled.data(), s);
        assertThat(cancelled.data().get("status").asString()).isEqualTo("CANCELLED");
        assertThat(cancelled.data().get("cancelReason").asString()).isEqualTo("MANUAL_CANCEL");
        manualCancellation(id);
        actorTime(cancelled, id, "cancelled", ADMIN);
        assertNulls(cancelled.data(), "completedById", "completedAt");
        assertDbNulls(id, "completed_by", "completed_at");
        if (started != null) {
            actorTime(cancelled, id, "started", WORKER, false);
            audit(id, event("REQUESTED", INBOUND), event("STARTED", WORKER), event("CANCELLED", ADMIN));
        } else {
            assertNulls(cancelled.data(), "startedById", "startedAt");
            assertDbNulls(id, "started_by", "started_at");
            audit(id, event("REQUESTED", INBOUND), event("CANCELLED", ADMIN));
        }
        actorTime(requested, id, "requested", INBOUND);
        assertThat(inventory()).isEqualTo(before);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(BadRequest.class)
    void rejectsInvalidRequestsWithoutWrites(BadRequest scenario) throws Exception {
        var s = stock(orgId);
        var body = body(s);
        switch (scenario) {
            case SAME_LOCATION -> body.put("toLocationId", s.from);
            case DIFFERENT_WAREHOUSES -> body.put("toLocationId", stock(orgId).to);
            case ZERO -> body.put("quantity", 0);
            case NEGATIVE -> body.put("quantity", -1);
            case MISSING_LOT -> body.remove("inventoryLotId");
            case MISSING_FROM -> body.remove("fromLocationId");
            case MISSING_TO -> body.remove("toLocationId");
            case MISSING_QUANTITY -> body.remove("quantity");
            case MISSING_REASON -> body.remove("reason");
            case BLANK_REASON -> body.put("reason", " \t ");
            case LONG_REASON -> body.put("reason", "r".repeat(256));
            case WRONG_FROM_TYPE -> changeLocation(s.from, "storage_type", "CHILLED");
            case WRONG_TO_TYPE -> changeLocation(s.to, "storage_type", "CHILLED");
            case INACTIVE_WAREHOUSE -> jdbc.update("update warehouse set status='INACTIVE' where id=?", s.warehouse);
            case DELETED_WAREHOUSE -> jdbc.update("update warehouse set status='DELETED' where id=?", s.warehouse);
            case INACTIVE_FROM -> changeLocation(s.from, "status", "INACTIVE");
            case INACTIVE_TO -> changeLocation(s.to, "status", "INACTIVE");
            case DELETED_FROM -> changeLocation(s.from, "status", "DELETED");
            case DELETED_TO -> changeLocation(s.to, "status", "DELETED");
            case DELETED_PRODUCT -> jdbc.update("update product set status='DELETED' where id=?", s.product);
            case EXPIRED -> expiration(s, -1);
            case INSUFFICIENT_AVAILABLE -> body.put("quantity", 11);
            case INSUFFICIENT_SPACE -> changeLocation(s.to, "used_capacity", 11);
            case MISSING_FROM_BALANCE -> jdbc.update("delete from inventory_balance_tb where id=?", s.balance);
            case FOREIGN_LOT -> body.put("inventoryLotId", stock(foreignOrgId).lot);
            case FOREIGN_FROM -> body.put("fromLocationId", stock(foreignOrgId).from);
            case FOREIGN_TO -> body.put("toLocationId", stock(foreignOrgId).to);
        }
        var before = writes();
        error(send(ADMIN, PATH, body), scenario.http, scenario.code);
        assertThat(writes()).isEqualTo(before);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void acceptsExactAvailableAndCapacityWithOrWithoutDestinationBalance(boolean existingDestination) throws Exception {
        var s = stock(orgId);
        expiration(s, 0);
        if (existingDestination) {
            tx.executeWithoutResult(status -> balance(em.getReference(InventoryLot.class, s.lot),
                    em.getReference(StorageLocation.class, s.to), 10, 0, 0, 5));
        }
        assertThat(jdbc.queryForObject("""
                select count(*) from inventory_balance_tb where inventory_lot_id=? and storage_location_id=?
                """, Long.class, s.lot, s.to)).isEqualTo(existingDestination ? 1L : 0L);
        var before = inventory();
        var body = body(s);
        body.put("reason", "r".repeat(255));
        var requested = send(ADMIN, PATH, body);
        assertThat(requested.status).isEqualTo(201);
        assertThat(inventory()).isEqualTo(before);
        assertThat(transition(ADMIN, requested.id(), "start").status).isEqualTo(200);
        assertThat(inventory()).isEqualTo(before);
        assertThat(transition(WORKER, requested.id(), "cancel").status).isEqualTo(200);
        assertThat(inventory()).isEqualTo(before);
    }


    @Test
    void acceptsMaximumIntegerCapacityAndRejectsOneUnitBeyondIt() throws Exception {
        var s = stock(orgId);
        jdbc.update("update storage_location set capacity=?, used_capacity=? where id=?",
                Integer.MAX_VALUE, Integer.MAX_VALUE - 10, s.to);
        var before = inventory();
        long id = create(ADMIN, s).id();
        assertThat(inventory()).isEqualTo(before);

        changeLocation(s.to, "used_capacity", Integer.MAX_VALUE - 9);
        var afterCapacityChange = writes();
        error(send(ADMIN, PATH, body(s)), 409, "INVALID_STATE");
        assertThat(writes()).isEqualTo(afterCapacityChange);
        rejectTransition(ADMIN, id, "start", 409, "INVALID_STATE");
        assertThat(row(id)).containsEntry("status", "REQUESTED");
        audit(id, event("REQUESTED", ADMIN));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Changed.class)
    void startRevalidatesAndCancellationSurvivesChangedConditions(Changed changed) throws Exception {
        var s = stock(orgId);
        long id = create(ADMIN, s).id();
        switch (changed) {
            case STOCK -> jdbc.update("""
                    update inventory_balance_tb set available_quantity=9,allocated_quantity=4,version=8 where id=?
                    """, s.balance);
            case SPACE -> changeLocation(s.to, "used_capacity", 11);
            case LOCATION -> changeLocation(s.to, "status", "DELETED");
            case EXPIRATION -> expiration(s, -1);
        }
        rejectTransition(ADMIN, id, "start", changed.http, changed.code);
        assertThat(row(id)).containsEntry("status", "REQUESTED");
        var before = inventory();
        assertThat(transition(WORKER, id, "cancel").status).isEqualTo(200);
        manualCancellation(id);
        audit(id, event("REQUESTED", ADMIN), event("CANCELLED", WORKER));
        assertThat(inventory()).isEqualTo(before);
    }

    @Test
    void cancelsInProgressAfterStockAndLocationChange() throws Exception {
        var s = stock(orgId);
        long id = create(ADMIN, s).id();
        assertThat(transition(WORKER, id, "start").status).isEqualTo(200);
        jdbc.update("update inventory_balance_tb set available_quantity=0,allocated_quantity=13,version=8 where id=?", s.balance);
        changeLocation(s.to, "status", "INACTIVE");
        changeLocation(s.to, "used_capacity", 20);
        var before = inventory();
        assertThat(transition(ADMIN, id, "cancel").status).isEqualTo(200);
        manualCancellation(id);
        audit(id, event("REQUESTED", ADMIN), event("STARTED", WORKER), event("CANCELLED", ADMIN));
        assertThat(inventory()).isEqualTo(before);
    }

    @Test
    void rejectsDuplicateAndTerminalTransitions() throws Exception {
        long id = create(ADMIN, stock(orgId)).id();
        assertThat(transition(WORKER, id, "start").status).isEqualTo(200);
        rejectTransition(ADMIN, id, "start", 409, "INVALID_STATE");
        assertThat(transition(ADMIN, id, "cancel").status).isEqualTo(200);
        rejectTransition(WORKER, id, "cancel", 409, "INVALID_STATE");
        rejectTransition(WORKER, id, "start", 409, "INVALID_STATE");
        audit(id, event("REQUESTED", ADMIN), event("STARTED", WORKER), event("CANCELLED", ADMIN));
    }

    @Test
    void rejectsStartAndCancelOfDirectCompletedFixture() throws Exception {
        var s = stock(orgId);
        long id = tx.execute(status -> {
            var user = em.getReference(User.class, accounts.get(ADMIN).id);
            var movement = InventoryMovement.builder()
                    .inventoryLot(em.getReference(InventoryLot.class, s.lot))
                    .fromLocation(em.getReference(StorageLocation.class, s.from))
                    .toLocation(em.getReference(StorageLocation.class, s.to))
                    .quantity(10).reason("Completed fixture").requestedBy(user).requestedAt(LocalDateTime.now()).build();
            movement.start(user, LocalDateTime.now());
            movement.complete(user, LocalDateTime.now());
            return persist(movement).getId();
        });
        assertThat(row(id)).containsEntry("status", "COMPLETED");
        rejectTransition(ADMIN, id, "start", 409, "INVALID_STATE");
        rejectTransition(WORKER, id, "cancel", 409, "INVALID_STATE");
        audit(id);
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"ORG_ADMIN", "INVENTORY_STAFF", "INBOUND_STAFF", "OUTBOUND_STAFF",
            "QUALITY_STAFF", "NO_ROLE", "ANONYMOUS"})
    void enforcesRoleMatrix(String actor) throws Exception {
        var s = stock(orgId);
        long id = create(ADMIN, s).id();
        String authenticated = actor.equals("ANONYMOUS") ? null : actor;
        int denied = authenticated == null ? 401 : 403;
        boolean mayTransition = actor.equals(ADMIN) || actor.equals(WORKER);
        if (mayTransition || actor.equals(INBOUND)) {
            create(actor, s);
        } else {
            var before = writes();
            assertThat(send(authenticated, PATH, body(s)).status).isEqualTo(denied);
            assertThat(writes()).isEqualTo(before);
        }
        if (mayTransition) {
            assertThat(transition(actor, id, "start").status).isEqualTo(200);
            assertThat(transition(actor, id, "cancel").status).isEqualTo(200);
            audit(id, event("REQUESTED", ADMIN), event("STARTED", actor), event("CANCELLED", actor));
        } else {
            var before = writes();
            assertThat(transition(authenticated, id, "start").status).isEqualTo(denied);
            assertThat(transition(authenticated, id, "cancel").status).isEqualTo(denied);
            assertThat(writes()).isEqualTo(before);
        }
    }

    @Test
    void blocksForeignMovementForStartAndCancel() throws Exception {
        long id = create(FOREIGN, stock(foreignOrgId)).id();
        rejectTransition(ADMIN, id, "start", 404, "NOT_FOUND");
        rejectTransition(WORKER, id, "cancel", 404, "NOT_FOUND");
        assertThat(transition(FOREIGN, id, "cancel").status).isEqualTo(200);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(Race.class)
    void serializesIndependentHttpTransitions(Race race) throws Exception {
        int repeats = System.getenv(MYSQL_PORT) == null ? 1 : 3;
        for (int iteration = 1; iteration <= repeats; iteration++) {
            var s = stock(orgId);
            var before = inventory();
            long id = create(INBOUND, s).id();
            if (race == Race.CANCEL_CANCEL) {
                assertThat(transition(WORKER, id, "start").status).isEqualTo(200);
            }
            var responses = race(id, race);
            for (var response : responses) {
                if (response.status == 409) {
                    error(response, 409, "INVALID_STATE");
                }
            }
            var first = responses.getFirst();
            var second = responses.getLast();
            String winner = first.status == 200 ? WORKER : ADMIN;
            var winningResponse = first.status == 200 ? first : second;
            switch (race) {
                case START_START -> {
                    assertThat(responses).extracting(Response::status).containsExactlyInAnyOrder(200, 409);
                    assertThat(row(id)).containsEntry("status", "IN_PROGRESS");
                    actorTime(winningResponse, id, "started", winner);
                    audit(id, event("REQUESTED", INBOUND), event("STARTED", winner));
                }
                case CANCEL_CANCEL -> {
                    assertThat(responses).extracting(Response::status).containsExactlyInAnyOrder(200, 409);
                    manualCancellation(id);
                    actorTime(winningResponse, id, "cancelled", winner);
                    audit(id, event("REQUESTED", INBOUND), event("STARTED", WORKER), event("CANCELLED", winner));
                }
                case START_CANCEL -> {
                    assertThat(first.status).isIn(200, 409);
                    assertThat(second.status).isEqualTo(200);
                    manualCancellation(id);
                    actorTime(second, id, "cancelled", ADMIN);
                    if (first.status == 200) {
                        actorTime(first, id, "started", WORKER);
                        audit(id, event("REQUESTED", INBOUND), event("STARTED", WORKER), event("CANCELLED", ADMIN));
                    } else {
                        assertDbNulls(id, "started_at", "started_by");
                        audit(id, event("REQUESTED", INBOUND), event("CANCELLED", ADMIN));
                    }
                }
            }
            assertThat(inventory()).isEqualTo(before);
            System.out.printf("MOVEMENT_RACE %s %d %d %d%n", race, iteration, first.status, second.status);
        }
    }

    private List<Response> race(long id, Race race) throws Exception {
        var arrivals = new CountDownLatch(2);
        var requests = new ArrayList<CompletableFuture<HttpResponse<byte[]>>>();
        try (var workerClient = HttpClient.newHttpClient(); var adminClient = HttpClient.newHttpClient()) {
            // Hold the row until both authenticated HTTP requests reach the locking SQL.
            tx.executeWithoutResult(status -> {
                jdbc.queryForObject("select id from inventory_movement_tb where id=? for update", Long.class, id);
                MovementLocks.arrivals = arrivals;
                try {
                    requests.add(realHttp(workerClient, WORKER, id, race == Race.CANCEL_CANCEL ? "cancel" : "start"));
                    requests.add(realHttp(adminClient, ADMIN, id, race == Race.START_START ? "start" : "cancel"));
                    assertThat(arrivals.await(10, TimeUnit.SECONDS)).as("both requests reached locking SQL").isTrue();
                    assertThat(requests).noneMatch(CompletableFuture::isDone);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("Interrupted waiting for competing requests", interrupted);
                } finally {
                    MovementLocks.arrivals = null;
                }
            });
            var responses = new ArrayList<Response>();
            for (var request : requests) {
                var response = request.get(15, TimeUnit.SECONDS);
                responses.add(new Response(response.statusCode(), json.readTree(response.body()), null, null));
            }
            return responses;
        }
    }

    private CompletableFuture<HttpResponse<byte[]>> realHttp(HttpClient client, String actor, long id, String action) {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + PATH + "/" + id + "/" + action))
                .timeout(Duration.ofSeconds(20)).header(HttpHeaders.AUTHORIZATION, tokens.get(actor))
                .POST(HttpRequest.BodyPublishers.noBody()).build();
        return client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
    }

    @Test
    @EnabledIfEnvironmentVariable(named = MYSQL_PORT, matches = ".+")
    void appliesMovementMigrationWithHibernateValidation() {
        assertThat(jdbc.queryForObject("""
                select count(*) from flyway_schema_history
                where script='V20261224_8__add_inventory_movement.sql' and success=true
                """, Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select database()", String.class)).isEqualTo("wms_issue29_test");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "MOVEMENT_POSTMAN_COLLECTION", matches = ".+")
    void runsPostmanOverRealHttpAndChecksCommittedDatabase() throws Exception {
        var s = stock(orgId);
        var foreign = stock(foreignOrgId);
        long foreignMovement = create(FOREIGN, foreign).id();
        var before = inventory();
        var foreignBefore = row(foreignMovement);
        var vars = new LinkedHashMap<String, Object>();
        vars.put("port", port);
        vars.put("password", password);
        for (String actor : List.of(ADMIN, WORKER, INBOUND, NO_ROLE, "OUTBOUND_STAFF", "QUALITY_STAFF")) {
            vars.put(actor, accounts.get(actor).login);
            vars.put(actor + "_id", accounts.get(actor).id);
        }
        vars.put("lot", s.lot);
        vars.put("from", s.from);
        vars.put("to", s.to);
        vars.put("foreign_lot", foreign.lot);
        vars.put("foreign_location", foreign.to);
        vars.put("foreign_movement", foreignMovement);
        String reason = "Postman " + tag();
        vars.put("reason", reason);
        runPostman("Lifecycle", vars);
        var ids = jdbc.queryForList("select id from inventory_movement_tb where reason=? order by id", Long.class, reason);
        assertThat(ids).hasSize(2);
        manualCancellation(ids.getFirst());
        manualCancellation(ids.getLast());
        audit(ids.getFirst(), event("REQUESTED", INBOUND), event("STARTED", WORKER), event("CANCELLED", ADMIN));
        audit(ids.getLast(), event("REQUESTED", ADMIN), event("CANCELLED", WORKER));
        assertThat(row(foreignMovement)).isEqualTo(foreignBefore);
        audit(foreignMovement, event("REQUESTED", FOREIGN));
        assertThat(inventory()).isEqualTo(before);
    }


    @Test
    @EnabledIfEnvironmentVariable(named = "MOVEMENT_POSTMAN_COLLECTION", matches = ".+")
    void verifiesCompletionAndAutomaticCancellationWithPostman() throws Exception {
        var success = stock(orgId);
        var stockShort = stock(orgId);
        var spaceShort = stock(orgId);
        var forbidden = stock(foreignOrgId);
        long successId = started(success, 10);
        long stockShortId = started(stockShort, 10);
        long spaceShortId = started(spaceShort, 10);
        long foreignId = create(FOREIGN, forbidden).id();
        assertThat(transition(FOREIGN, foreignId, "start").status).isEqualTo(200);
        reduceAvailabilityOrSpace(stockShort, true);
        reduceAvailabilityOrSpace(spaceShort, false);
        var stockBefore = List.of(point(stockShort.lot, stockShort.from), point(stockShort.lot, stockShort.to));
        var spaceBefore = List.of(point(spaceShort.lot, spaceShort.from), point(spaceShort.lot, spaceShort.to));
        var foreignBefore = row(foreignId);
        long trades = tradeCount();
        var vars = new LinkedHashMap<String, Object>();
        vars.put("port", port);
        vars.put("password", password);
        for (String actor : List.of(ADMIN, WORKER, INBOUND, NO_ROLE)) {
            vars.put(actor, accounts.get(actor).login);
            vars.put(actor + "_id", accounts.get(actor).id);
        }
        vars.put("complete_id", successId);
        vars.put("complete_lot", success.lot);
        vars.put("complete_from", success.from);
        vars.put("complete_to", success.to);
        vars.put("stock_short_id", stockShortId);
        vars.put("space_short_id", spaceShortId);
        vars.put("foreign_movement", foreignId);
        runPostman("Completion", vars);
        inNewTransaction(() -> {
            assertThat(row(successId)).containsEntry("status", "COMPLETED")
                    .containsEntry("completed_by", accounts.get(WORKER).id);
            completedLedger(successId, success, 10, WORKER);
            assertThat(point(success.lot, success.from)).isEqualTo(new Point(true, 0, 3, 2, 8, 5));
            assertThat(point(success.lot, success.to)).isEqualTo(new Point(true, 10, 0, 0, 0, 20));
            automaticallyCancelled(stockShortId, true, ADMIN);
            automaticallyCancelled(spaceShortId, false, WORKER);
            assertThat(List.of(point(stockShort.lot, stockShort.from), point(stockShort.lot, stockShort.to))).isEqualTo(stockBefore);
            assertThat(List.of(point(spaceShort.lot, spaceShort.from), point(spaceShort.lot, spaceShort.to))).isEqualTo(spaceBefore);
            assertThat(row(foreignId)).isEqualTo(foreignBefore);
            audit(foreignId, event("REQUESTED", FOREIGN), event("STARTED", FOREIGN));
            assertThat(tradeCount()).isEqualTo(trades + 2);
        });
    }


    private void runPostman(String folder, Map<String, Object> vars) throws Exception {
        var command = new ArrayList<>(List.of("postman", "collection", "run", System.getenv("MOVEMENT_POSTMAN_COLLECTION"),
                "-i", folder, "--ignore-redirects", "--no-report-events", "--timeout", "75000", "--timeout-request", "5000"));
        vars.forEach((key, value) -> {
            command.add("--env-var");
            command.add(key + "=" + value);
        });

        var process = new ProcessBuilder(command).redirectErrorStream(true).start();
        var lines = CompletableFuture.supplyAsync(() -> {
            try (var output = process.inputReader(StandardCharsets.UTF_8)) {
                return output.lines().map(String::strip)
                        .filter(line -> line.matches("[|│]\\s*(requests|assertions)\\s*[|│]\\s*\\d+\\s*[|│]\\s*\\d+\\s*[|│]")
                                || line.matches("[✓✔√✗×✖\\d.\\s]*\\[MV_[A-Z0-9_]+\\]"))
                        .toList();
            } catch (java.io.IOException failure) {
                throw new java.io.UncheckedIOException(failure);
            }
        });
        try {
            assertThat(process.waitFor(85, TimeUnit.SECONDS)).as("Postman completes").isTrue();
            var safeOutput = lines.get(5, TimeUnit.SECONDS);
            safeOutput.stream().filter(line -> line.contains("|") || !line.startsWith("√"))
                    .forEach(line -> System.out.println("MOVEMENT_POSTMAN " + folder + " " + line));
            assertThat(process.exitValue()).as("Postman CLI exit code").isZero();
            assertThat(safeOutput).anyMatch(line -> line.contains("assertions"));
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void completesAndPersistsQuantitiesActorsAndLedger(boolean existingDestination) throws Exception {
        var s = stock(orgId);
        if (existingDestination) {
            seedBalance(s.lot, s.to, 2, 3, 5, 5);
        }
        long id = started(s, 10);
        var from = point(s.lot, s.from);
        var to = point(s.lot, s.to);
        long total = physical(s.lot);
        long trades = tradeCount();
        var result = transition(existingDestination ? WORKER : ADMIN, id, "complete");
        String actor = existingDestination ? WORKER : ADMIN;
        completedResponse(result, id, s, actor, 10);
        assertThat(point(s.lot, s.from)).isEqualTo(from.change(-10, -10, 1));
        var destination = point(s.lot, s.to);
        assertThat(destination).isEqualTo(to.change(10, 10, existingDestination ? 1 : 0));
        assertThat(physical(s.lot)).isEqualTo(total);
        assertThat(tradeCount()).isEqualTo(trades + 2);
        completedLedger(id, s, 10, actor);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void automaticCancellationCommitsBeforeHttpConflict(boolean insufficientStock) throws Exception {
        var s = stock(orgId);
        long id = started(s, 10);
        reduceAvailabilityOrSpace(s, insufficientStock);
        var before = committedSnapshot();
        error(transition(ADMIN, id, "complete"), 409, cancellationCode(insufficientStock));
        inNewTransaction(() -> {
            automaticallyCancelled(id, insufficientStock, ADMIN);
            assertThat(inventory()).isEqualTo(before.inventory);
            assertThat(allTrades()).isEqualTo(before.trades);
        });
        rejectCompletion(ADMIN, id, 409, "INVALID_STATE");
    }

    @ParameterizedTest
    @CsvSource({
            "REQUESTED,409,INVALID_STATE", "COMPLETED,409,INVALID_STATE",
            "CANCELLED,409,INVALID_STATE", "FOREIGN,404,NOT_FOUND", "MISSING,404,NOT_FOUND",
            "ANONYMOUS,401,-", "INBOUND_STAFF,403,-", "OUTBOUND_STAFF,403,-",
            "QUALITY_STAFF,403,-", "NO_ROLE,403,-",
            "EXPIRED,409,INVALID_STATE", "INACTIVE,409,INVALID_STATE", "DELETED,404,NOT_FOUND",
            "WRONG_TYPE,400,INVALID_REQUEST"
    })
    void refusesIneligibleCompletionWithoutWrites(String scenario, int status, String code) throws Exception {
        var s = stock(scenario.equals("FOREIGN") ? foreignOrgId : orgId);
        String actor = ADMIN;
        long id;
        switch (scenario) {
            case "REQUESTED" -> id = create(INBOUND, s).id();
            case "COMPLETED" -> {
                id = started(s, 6);
                assertThat(transition(WORKER, id, "complete").status).isEqualTo(200);
            }
            case "CANCELLED" -> {
                id = started(s, 6);
                assertThat(transition(WORKER, id, "cancel").status).isEqualTo(200);
            }
            case "FOREIGN" -> {
                id = create(FOREIGN, s).id();
                assertThat(transition(FOREIGN, id, "start").status).isEqualTo(200);
            }
            case "MISSING" -> id = Long.MAX_VALUE;
            default -> {
                id = started(s, 6);
                switch (scenario) {
                    case "ANONYMOUS" -> actor = null;
                    case INBOUND, "OUTBOUND_STAFF", "QUALITY_STAFF", NO_ROLE -> actor = scenario;
                    case "EXPIRED" -> expiration(s, -1);
                    case "INACTIVE" -> changeLocation(s.to, "status", "INACTIVE");
                    case "DELETED" -> changeLocation(s.from, "status", "DELETED");
                    case "WRONG_TYPE" -> changeLocation(s.to, "storage_type", "CHILLED");
                    default -> throw new AssertionError(scenario);
                }
            }
        }
        rejectCompletion(actor, id, status, code);
    }

    @ParameterizedTest
    @EnumSource(FailedWrite.class)
    void rollsBackInjectedDatabaseFailureAndRetries(FailedWrite failure) throws Exception {
        var s = stock(orgId);
        long id = started(s, 6);
        String faultLocation = "MV-" + tag();
        if (failure == FailedWrite.LOCATION_UPDATE) {
            changeLocation(s.to, "code", faultLocation);
        }
        String constraint = "mv_test_" + failure.name().toLowerCase(Locale.ROOT);
        String table = switch (failure) {
            case DESTINATION_INSERT -> "inventory_balance_tb";
            case LOCATION_UPDATE -> "storage_location";
            case SECOND_LEDGER_INSERT -> "inventory_transaction_tb";
        };
        String predicate = switch (failure) {
            case DESTINATION_INSERT -> "storage_location_id <> " + s.to;
            case LOCATION_UPDATE -> "code <> '" + faultLocation + "' or used_capacity <> 16";
            case SECOND_LEDGER_INSERT -> "reference_id <> " + id + " or type <> 'MOVE_IN'";
        };

        var before = committedSnapshot();
        jdbc.execute("alter table " + table + " add constraint " + constraint + " check (" + predicate + ")");
        try {
            var response = mvc.perform(post(PATH + "/" + id + "/complete")
                    .header(HttpHeaders.AUTHORIZATION, tokens.get(WORKER))).andReturn();
            assertThat(response.getResponse().getStatus()).isBetween(400, 599);
            assertThat(response.getResolvedException()).isNotNull();
            assertThat(org.springframework.core.NestedExceptionUtils.getMostSpecificCause(response.getResolvedException())
                    .getMessage()).containsIgnoringCase(constraint);
            assertThat(committedSnapshot()).isEqualTo(before);
        } finally {
            jdbc.execute("alter table " + table + (mysql() ? " drop check " : " drop constraint ") + constraint);
        }

        completedResponse(transition(WORKER, id, "complete"), id, s, WORKER, 6);
        assertThat(point(s.lot, s.from)).isEqualTo(new Point(true, 4, 3, 2, 8, 9));
        assertThat(point(s.lot, s.to)).isEqualTo(new Point(true, 6, 0, 0, 0, 16));
        completedLedger(id, s, 6, WORKER);
    }

    private void rejectCompletion(String actor, long id, int status, String code) throws Exception {
        var before = committedSnapshot();
        var result = transition(actor, id, "complete");
        if ("-".equals(code)) {
            assertThat(result.status).isEqualTo(status);
        } else {
            error(result, status, code);
        }
        assertThat(committedSnapshot()).isEqualTo(before);
    }

    private void completedResponse(Response response, long id, Stock s, String actor, int quantity) {
        assertThat(response.status).as("completion (%s)", response.body.path("code")).isEqualTo(200);
        var data = response.data();
        assertThat(data.get("id").asLong()).isEqualTo(id);
        assertThat(data.get("inventoryLotId").asLong()).isEqualTo(s.lot);
        assertThat(data.get("fromLocationId").asLong()).isEqualTo(s.from);
        assertThat(data.get("toLocationId").asLong()).isEqualTo(s.to);
        assertThat(data.get("quantity").asInt()).isEqualTo(quantity);
        assertThat(data.get("status").asString()).isEqualTo("COMPLETED");
        assertThat(row(id)).containsEntry("status", "COMPLETED");
        actorTime(response, id, "completed", actor);
        assertNulls(data, "cancelReason", "cancelledById", "cancelledAt");
    }

    private void completedLedger(long id, Stock s, int quantity, String actor) {
        long destination = jdbc.queryForObject("""
                select id from inventory_balance_tb where inventory_lot_id=? and storage_location_id=?
                """, Long.class, s.lot, s.to);
        assertThat(jdbc.query("""
                select type,inventory_balance_id,available_delta,allocated_delta,quarantined_delta,reference_id,created_by
                from inventory_transaction_tb where reference_type='INVENTORY_MOVEMENT' and reference_id=? order by id
                """, (rs, index) -> new MovementTrade(rs.getString(1), rs.getLong(2), rs.getInt(3),
                rs.getInt(4), rs.getInt(5), rs.getLong(6), rs.getLong(7)), id))
                .containsExactly(new MovementTrade("MOVE_OUT", s.balance, -quantity, 0, 0, id, accounts.get(actor).id),
                        new MovementTrade("MOVE_IN", destination, quantity, 0, 0, id, accounts.get(actor).id));
        audit(id, event("REQUESTED", INBOUND), event("STARTED", WORKER), event("COMPLETED", actor));
    }

    private void automaticallyCancelled(long id, boolean insufficientStock, String actor) {
        assertThat(row(id)).containsEntry("status", "CANCELLED")
                .containsEntry("cancel_reason", insufficientStock ? "INSUFFICIENT_STOCK" : "INSUFFICIENT_CAPACITY");
        assertThat(row(id).get("cancelled_at")).isNotNull();
        assertDbNulls(id, "cancelled_by", "completed_by", "completed_at");
        audit(id, event("REQUESTED", INBOUND), event("STARTED", WORKER), event("AUTO_CANCELLED", actor));
        assertThat(jdbc.queryForObject("""
                select count(*) from inventory_transaction_tb where reference_type='INVENTORY_MOVEMENT' and reference_id=?
                """, Long.class, id)).isZero();
    }

    private void reduceAvailabilityOrSpace(Stock s, boolean insufficientStock) {
        if (insufficientStock) {
            jdbc.update("""
                    update inventory_balance_tb set available_quantity=9, allocated_quantity=4, version=8 where id=?
                    """, s.balance);
        } else {
            changeLocation(s.to, "used_capacity", 11);
        }
    }

    private String cancellationCode(boolean insufficientStock) {
        return insufficientStock ? "INSUFFICIENT_STOCK" : "INVALID_STATE";
    }

    private long started(Stock s, int quantity) throws Exception {
        var request = body(s);
        request.put("quantity", quantity);
        var response = send(INBOUND, PATH, request);
        assertThat(response.status).as("request movement (%s)", response.body.path("code")).isEqualTo(201);
        long id = response.id();
        assertThat(transition(WORKER, id, "start").status).isEqualTo(200);
        return id;
    }

    private long seedBalance(long lot, long location, int available, int allocated, int quarantined, long version) {
        return tx.execute(status -> balance(em.getReference(InventoryLot.class, lot),
                em.getReference(StorageLocation.class, location), available, allocated, quarantined, version));
    }

    private Point point(long lot, long location) {
        return jdbc.queryForObject("""
                select b.id,b.available_quantity,b.allocated_quantity,b.quarantined_quantity,b.version,l.used_capacity
                from storage_location l left join inventory_balance_tb b
                    on b.storage_location_id=l.id and b.inventory_lot_id=?
                where l.id=?
                """, (rs, index) -> new Point(rs.getObject(1) != null, rs.getInt(2), rs.getInt(3),
                rs.getInt(4), rs.getLong(5), rs.getInt(6)), lot, location);
    }

    private long physical(long lot) {
        return jdbc.queryForObject("""
                select sum(available_quantity+allocated_quantity+quarantined_quantity)
                from inventory_balance_tb where inventory_lot_id=?
                """, Long.class, lot);
    }

    private long tradeCount() {
        return jdbc.queryForObject("select count(*) from inventory_transaction_tb", Long.class);
    }

    private List<Map<String, Object>> allTrades() {
        return jdbc.queryForList("select * from inventory_transaction_tb order by id");
    }

    private CompletionSnapshot committedSnapshot() {
        return newTransaction().execute(status -> new CompletionSnapshot(
                inventory(), allTrades(), jdbc.queryForList("select * from inventory_movement_tb order by id"),
                jdbc.queryForList("select * from audit_log_tb order by id")));
    }

    private void inNewTransaction(Runnable check) {
        newTransaction().executeWithoutResult(status -> check.run());
    }

    private TransactionTemplate newTransaction() {
        var fresh = new TransactionTemplate(transactionManager);
        fresh.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return fresh;
    }

    private boolean mysql() {
        return System.getenv(MYSQL_PORT) != null;
    }

    private record Point(boolean present, int available, int allocated, int quarantined, long version, int used) {
        Point change(int availableDelta, int usedDelta, int versionDelta) {
            return new Point(true, available + availableDelta, allocated, quarantined, version + versionDelta, used + usedDelta);
        }
    }

    private record CompletionSnapshot(List<Object> inventory, List<Map<String, Object>> trades,
                                      List<Map<String, Object>> movements, List<Map<String, Object>> audits) {}
    private record MovementTrade(String type, long balance, int available, int allocated, int quarantined,
                                 long referenceId, long actor) {}
    private enum FailedWrite { DESTINATION_INSERT, LOCATION_UPDATE, SECOND_LEDGER_INSERT }


    @ParameterizedTest(name = "{0} #{1}")
    @EnabledIfEnvironmentVariable(named = MYSQL_PORT, matches = ".+")
    @CsvSource({
            "DUPLICATE,1", "DUPLICATE,2", "DUPLICATE,3",
            "MANUAL_CANCEL,1", "MANUAL_CANCEL,2", "MANUAL_CANCEL,3",
            "SOURCE,1", "SOURCE,2", "SOURCE,3",
            "CAPACITY,1", "CAPACITY,2", "CAPACITY,3",
            "NEW_DESTINATION,1", "NEW_DESTINATION,2", "NEW_DESTINATION,3",
            "OPPOSITE,1", "OPPOSITE,2", "OPPOSITE,3",
            "PUTAWAY,1", "PUTAWAY,2", "PUTAWAY,3"
    })
    void competesInIndependentMysqlTransactions(CompletionRace scenario, int iteration) throws Exception {
        assertRepeatableRead();
        var a = stock(orgId);
        long c = newLocation(a, 15, 30);
        var b = switch (scenario) {
            case SOURCE -> new Stock(a.warehouse, a.product, a.lot, a.from, c, a.balance);
            case CAPACITY, NEW_DESTINATION -> new Stock(a.warehouse, a.product, a.lot, c, a.to,
                    seedBalance(a.lot, c, 10, 3, 2, 7));
            case OPPOSITE -> new Stock(a.warehouse, a.product, a.lot, a.to, a.from,
                    seedBalance(a.lot, a.to, 10, 0, 0, 5));
            default -> a;
        };
        if (scenario == CompletionRace.OPPOSITE) {
            changeLocation(a.from, "capacity", 30);
        }
        if (scenario == CompletionRace.NEW_DESTINATION || scenario == CompletionRace.PUTAWAY && iteration != 3) {
            changeLocation(a.to, "capacity", 30);
        }
        long first = started(a, 6);
        long second = switch (scenario) {
            case DUPLICATE, MANUAL_CANCEL, PUTAWAY -> first;
            default -> started(b, 6);
        };
        long initialPhysical = physical(a.lot);
        long initialTradeCount = tradeCount();
        List<Long> locations = List.of(a.from, a.to, c);
        var initial = new LinkedHashMap<Long, Point>();
        locations.forEach(location -> initial.put(location, point(a.lot, location)));

        jdbc.execute("set global log_output='TABLE'");
        jdbc.execute("set global general_log=ON");
        var traceStart = jdbc.queryForObject("select current_timestamp(6)", java.sql.Timestamp.class);
        RaceOutcome outcome;
        try {
            outcome = completeRace(a, scenario, first, second);
        } finally {
            jdbc.execute("set global general_log=OFF");
        }
        var replies = outcome.responses;
        var left = replies.getFirst();
        var right = replies.getLast();
        System.out.printf("MV_COMPLETE_RACE %s %d HTTP %d/%d WAITS %d%n",
                scenario, iteration, left.status, right.status, outcome.waitingThreads);
        assertThat(replies).extracting(Response::status).allMatch(status -> status == 200 || status == 409);
        if (scenario == CompletionRace.NEW_DESTINATION || scenario == CompletionRace.OPPOSITE
                || scenario == CompletionRace.PUTAWAY && iteration != 3) {
            assertThat(replies).extracting(Response::status).containsExactly(200, 200);
        } else {
            assertThat(replies).extracting(Response::status).containsExactlyInAnyOrder(200, 409);
        }

        var expected = new LinkedHashMap<>(initial);
        int moves = 0;
        int putaways = 0;
        if (left.status == 200) {
            completedResponse(left, first, a, WORKER, 6);
            completedLedger(first, a, 6, WORKER);
            applyMove(expected, a);
            moves++;
        }
        if (scenario == CompletionRace.DUPLICATE) {
            if (right.status == 200) {
                completedResponse(right, first, a, ADMIN, 6);
                completedLedger(first, a, 6, ADMIN);
                applyMove(expected, a);
                moves++;
            }
            error(left.status == 409 ? left : right, 409, "INVALID_STATE");
        } else if (scenario == CompletionRace.MANUAL_CANCEL) {
            error(left.status == 409 ? left : right, 409, "INVALID_STATE");
            if (right.status == 200) {
                manualCancellation(first);
                actorTime(right, first, "cancelled", ADMIN);
                audit(first, event("REQUESTED", INBOUND), event("STARTED", WORKER), event("CANCELLED", ADMIN));
            }
        } else if (scenario == CompletionRace.PUTAWAY) {
            if (right.status == 200) {
                addDestination(expected, a.to);
                putaways++;
                assertThat(jdbc.queryForList("""
                        select t.available_delta from inventory_transaction_tb t join inventory_balance_tb b
                            on b.id=t.inventory_balance_id
                        where t.reference_type='PUTAWAY_LINE' and t.reference_id=? and t.type='PUTAWAY'
                            and b.inventory_lot_id=? and b.storage_location_id=?
                        """, Integer.class, first, a.lot, a.to)).containsExactly(6);
                if (left.status == 409) {
                    error(left, 409, "INVALID_STATE");
                    automaticallyCancelled(first, false, WORKER);
                }
            } else {
                assertThat(right.body.path("code").asString()).isEqualTo("INVALID_STATE");
                assertThat(jdbc.queryForObject("""
                        select count(*) from inventory_transaction_tb
                        where reference_type='PUTAWAY_LINE' and reference_id=?
                        """, Long.class, first)).isZero();
            }
        } else {
            if (right.status == 200) {
                completedResponse(right, second, b, ADMIN, 6);
                completedLedger(second, b, 6, ADMIN);
                applyMove(expected, b);
                moves++;
            }
            if (left.status == 409 || right.status == 409) {
                boolean stockShort = scenario == CompletionRace.SOURCE;
                error(left.status == 409 ? left : right, 409, cancellationCode(stockShort));
                automaticallyCancelled(left.status == 409 ? first : second, stockShort, left.status == 409 ? WORKER : ADMIN);
            }
        }
        for (long location : locations) {
            assertThat(point(a.lot, location)).as("final balance and used capacity at location %s", location)
                    .isEqualTo(expected.get(location));
        }
        assertThat(physical(a.lot)).isEqualTo(initialPhysical + 6L * putaways);
        assertThat(tradeCount()).isEqualTo(initialTradeCount + moves * 2L + putaways);
        assertLockQueries(traceStart, first, second, a, b, scenario, left, right);
    }

    private RaceOutcome completeRace(Stock s, CompletionRace scenario, long first, long second) throws Exception {
        String table = switch (scenario) {
            case DUPLICATE, MANUAL_CANCEL -> "inventory_movement_tb";
            default -> "storage_location";
        };
        long blocker = switch (scenario) {
            case DUPLICATE, MANUAL_CANCEL -> first;
            case SOURCE, OPPOSITE -> s.from;
            default -> s.to;
        };
        var worker = new java.util.concurrent.atomic.AtomicReference<CompletableFuture<Response>>();
        var admin = new java.util.concurrent.atomic.AtomicReference<CompletableFuture<Response>>();
        try (var workerClient = HttpClient.newHttpClient(); var adminClient = HttpClient.newHttpClient()) {
            int waits = tx.execute(status -> {
                jdbc.queryForObject("select id from " + table + " where id=? for update", Long.class, blocker);
                worker.set(realHttp(workerClient, WORKER, first, "complete").thenApply(this::httpResponse));
                if (scenario == CompletionRace.PUTAWAY) {
                    admin.set(CompletableFuture.supplyAsync(() -> putaway(s, first)));
                } else {
                    String action = scenario == CompletionRace.MANUAL_CANCEL ? "cancel" : "complete";
                    admin.set(realHttp(adminClient, ADMIN, second, action).thenApply(this::httpResponse));
                }
                return waitForDistinctLockRequests();
            });
            return new RaceOutcome(List.of(worker.get().get(20, TimeUnit.SECONDS),
                    admin.get().get(20, TimeUnit.SECONDS)), waits);
        }
    }

    private int waitForDistinctLockRequests() {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        do {
            int count = jdbc.queryForObject("""
                    select count(distinct w.requesting_thread_id)
                    from performance_schema.data_lock_waits w
                    join performance_schema.data_locks l on l.engine_lock_id=w.requesting_engine_lock_id
                    where l.object_schema=database() and l.object_name in ('inventory_movement_tb','storage_location','warehouse')
                    """, Integer.class);
            if (count >= 2) {
                return count;
            }
            try {
                Thread.sleep(25);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted waiting for two MySQL lock waiters", interrupted);
            }
        } while (System.nanoTime() < deadline);
        throw new AssertionError("Two distinct MySQL sessions did not enter the lock wait graph");
    }

    private Response httpResponse(HttpResponse<byte[]> response) {
        return new Response(response.statusCode(), json.readTree(response.body()), null, null);
    }

    private Response putaway(Stock s, long reference) {
        try {
            inventoryChangeService.putaway(orgId, s.lot, s.to, 6, reference, accounts.get(ADMIN).id);
            return new Response(200, json.createObjectNode(), null, null);
        } catch (ApiException rejected) {
            return new Response(rejected.getErrorCode().getStatus().value(),
                    json.createObjectNode().put("code", rejected.getErrorCode().name()), null, null);
        }
    }

    private void applyMove(Map<Long, Point> expected, Stock source) {
        expected.compute(source.from, (key, point) -> point.change(-6, -6, 1));
        addDestination(expected, source.to);
    }

    private void addDestination(Map<Long, Point> expected, long to) {
        expected.compute(to, (key, point) -> point.change(6, 6, point.present ? 1 : 0));
    }

    private long newLocation(Stock s, int used, int capacity) {
        return tx.execute(status -> persist(StorageLocation.builder().warehouse(em.getReference(Warehouse.class, s.warehouse))
                .code("THIRD").storageType(StorageType.AMBIENT).status(InventoryStatus.ACTIVE)
                .capacity(capacity).usedCapacity(used).build()).getId());
    }

    @ParameterizedTest(name = "{0} #{1}")
    @EnabledIfEnvironmentVariable(named = MYSQL_PORT, matches = ".+")
    @CsvSource({
            "STOCK_DECREASED,1", "STOCK_DECREASED,2", "STOCK_DECREASED,3",
            "SPACE_DECREASED,1", "SPACE_DECREASED,2", "SPACE_DECREASED,3",
            "SPACE_RESTORED,1", "SPACE_RESTORED,2", "SPACE_RESTORED,3"
    })
    void completesWithCurrentRowsAfterOuterTransactionPreload(Preload scenario, int iteration) throws Exception {
        assertRepeatableRead();
        var s = stock(orgId);
        seedBalance(s.lot, s.to, 10, 0, 0, 5);
        long id = started(s, 6);
        if (scenario == Preload.SPACE_RESTORED) {
            changeLocation(s.to, "used_capacity", 16);
        }
        long trades = tradeCount();
        var outside = new java.util.concurrent.atomic.AtomicReference<List<Point>>();
        InventoryMovementStatus returned = null;
        ApiException rejected = null;
        try {
            returned = tx.execute(status -> {
                assertRepeatableRead();
                var from = em.find(InventoryBalance.class, s.balance);
                var to = em.find(StorageLocation.class, s.to);
                em.find(StorageLocation.class, s.from);
                int cachedStock = from.getAvailableQuantity();
                int cachedSpace = to.getUsedCapacity();
                CompletableFuture.runAsync(() -> inNewTransaction(() -> {
                    switch (scenario) {
                        case STOCK_DECREASED -> jdbc.update("""
                                update inventory_balance_tb set available_quantity=5, allocated_quantity=8, version=8 where id=?
                                """, s.balance);
                        case SPACE_DECREASED -> changeLocation(s.to, "used_capacity", 16);
                        case SPACE_RESTORED -> changeLocation(s.to, "used_capacity", 10);
                    }
                    outside.set(List.of(point(s.lot, s.from), point(s.lot, s.to)));
                })).orTimeout(10, TimeUnit.SECONDS).join();

                assertThat(em.find(InventoryBalance.class, s.balance).getAvailableQuantity()).isEqualTo(cachedStock);
                assertThat(em.find(StorageLocation.class, s.to).getUsedCapacity()).isEqualTo(cachedSpace);
                assertThat(point(s.lot, s.from).available).isEqualTo(cachedStock);
                assertThat(point(s.lot, s.to).used).isEqualTo(cachedSpace);
                assertThat(outside.get()).isNotEqualTo(List.of(point(s.lot, s.from), point(s.lot, s.to)));
                return movementService.completeMovement(orgId, accounts.get(ADMIN).id, id).getStatus();
            });
        } catch (ApiException failure) {
            rejected = failure;
        }
        String actual = String.valueOf(row(id).get("status"));
        System.out.printf("MV_COMPLETE_PRELOAD %s %d DB %s REASON %s RETURN %s EXCEPTION %s LEDGER_DELTA %d%n",
                scenario, iteration, actual, row(id).get("cancel_reason"), returned,
                rejected == null ? "NONE" : rejected.getErrorCode(), tradeCount() - trades);
        if (scenario == Preload.SPACE_RESTORED) {
            assertThat(actual).as("capacity restored in the external transaction").isEqualTo("COMPLETED");
            assertThat(returned).isEqualTo(InventoryMovementStatus.COMPLETED);
            assertThat(point(s.lot, s.from)).isEqualTo(outside.get().getFirst().change(-6, -6, 1));
            assertThat(point(s.lot, s.to)).isEqualTo(outside.get().getLast().change(6, 6, 1));
            assertThat(tradeCount()).isEqualTo(trades + 2);
            completedLedger(id, s, 6, ADMIN);
        } else {
            assertThat(point(s.lot, s.from)).isEqualTo(outside.get().getFirst());
            assertThat(point(s.lot, s.to)).isEqualTo(outside.get().getLast());
            assertThat(tradeCount()).isEqualTo(trades);
            assertThat(actual).as("external shortage commits the automatic cancellation").isEqualTo("CANCELLED");
            assertThat(returned).isEqualTo(InventoryMovementStatus.CANCELLED);
            automaticallyCancelled(id, scenario == Preload.STOCK_DECREASED, ADMIN);
        }
        assertThat(rejected).isNull();
    }

    private enum Preload { STOCK_DECREASED, SPACE_DECREASED, SPACE_RESTORED }


    private void assertRepeatableRead() {
        assertThat(jdbc.queryForObject("select @@session.transaction_isolation", String.class)).isEqualTo("REPEATABLE-READ");
        assertThat(jdbc.queryForObject("select @@global.transaction_isolation", String.class)).isEqualTo("REPEATABLE-READ");
    }

    private void assertLockQueries(java.sql.Timestamp start, long first, long second, Stock a, Stock b,
                                   CompletionRace scenario, Response left, Response right) {
        var sessions = new LinkedHashMap<Long, List<LockQuery>>();
        jdbc.query("""
                select thread_id, argument from mysql.general_log
                where event_time>=? and command_type='Query' and lower(argument) like 'select%for update%'
                order by event_time
                """, rs -> {
            String sql = rs.getString("argument").toLowerCase(Locale.ROOT);
            var query = LockQuery.parse(sql);
            if (query != null) {
                sessions.computeIfAbsent(rs.getLong("thread_id"), key -> new ArrayList<>()).add(query);
            }
        }, start);

        var attempts = sessions.values().stream()
                .filter(queries -> queries.stream().anyMatch(q -> q.table.equals("inventory_movement_tb")
                        && (q.id == first || q.id == second)))
                .toList();
        assertThat(attempts).hasSize(scenario == CompletionRace.PUTAWAY ? 1 : 2);
        int locationPairs = 0;
        for (var attempt : attempts) {
            assertThat(attempt.getFirst().table).isEqualTo("inventory_movement_tb");
            var positionLocks = attempt.stream().filter(q -> q.table.equals("storage_location")).toList();
            if (positionLocks.isEmpty()) {
                continue;
            }
            locationPairs++;
            Stock stock = attempt.getFirst().id == first ? a : b;
            // Each location is locked, detached and locked again before balance locks.
            long low = Math.min(stock.from, stock.to);
            long high = Math.max(stock.from, stock.to);
            assertThat(positionLocks.stream().map(LockQuery::id).toList())
                    .containsExactly(low, low, high, high);
            var directBalances = attempt.stream().filter(q -> q.table.equals("inventory_balance_tb")).map(LockQuery::id).toList();
            assertThat(directBalances).isNotEmpty().isSorted();
            assertThat(attempt.lastIndexOf(positionLocks.getLast())).isLessThan(attempt.indexOf(
                    attempt.stream().filter(q -> q.table.equals("inventory_balance_tb")).findFirst().orElseThrow()));
            if (scenario == CompletionRace.OPPOSITE) {
                assertThat(directBalances).containsExactly(Math.min(a.balance, b.balance), Math.max(a.balance, b.balance));
            }
        }
        int expectedPairs = switch (scenario) {
            case DUPLICATE -> 1;
            case MANUAL_CANCEL -> left.status == 200 ? 1 : 0;
            case PUTAWAY -> 1;
            default -> 2;
        };
        assertThat(locationPairs).isEqualTo(expectedPairs);
        if (scenario == CompletionRace.PUTAWAY) {
            assertThat(sessions.values()).anySatisfy(queries -> {
                assertThat(queries.getFirst()).isEqualTo(new LockQuery("storage_location", a.to));
                assertThat(queries).noneMatch(q -> q.table.equals("inventory_movement_tb"));
            });
        }
        System.out.printf("MV_COMPLETE_LOCK %s MOVEMENT_SESSIONS %d LOCATION_PAIRS %d%n",
                scenario, attempts.size(), locationPairs);
    }

    private record LockQuery(String table, long id) {
        private static final java.util.regex.Pattern FROM = java.util.regex.Pattern.compile(
                "\\bfrom\\s+(inventory_movement_tb|storage_location|inventory_balance_tb)\\b");
        private static final java.util.regex.Pattern ID = java.util.regex.Pattern.compile("\\bid\\s*=\\s*(\\d+)");

        static LockQuery parse(String sql) {
            if (sql.startsWith("select id from ")) {
                return null; // The test's blocker query.
            }
            var from = FROM.matcher(sql);
            var id = ID.matcher(sql);
            if (!from.find() || !id.find()) {
                return null; // A natural-key balance lookup has no primary-key predicate.
            }
            return new LockQuery(from.group(1), Long.parseLong(id.group(1)));
        }
    }

    private record RaceOutcome(List<Response> responses, int waitingThreads) {}
    private enum CompletionRace { DUPLICATE, MANUAL_CANCEL, SOURCE, CAPACITY, NEW_DESTINATION, OPPOSITE, PUTAWAY }


    private static final String LOCATIONS = "/api/storage-locations";
    private static final String LOCATION_STOCK = "/api/inventory/locations/";
    private ReadFixture readFixture;

    @Test
    void readsStorageLocationsWithSortingFiltersAndExactCounts() throws Exception {
        var f = readFixture();
        var before = readSnapshot();
        var defaultOrder = f.locations.stream()
                .sorted(java.util.Comparator.comparing(ReadLocation::code).thenComparingLong(ReadLocation::id)).toList();
        assertPaged(LOCATIONS, "id", defaultOrder.stream().map(ReadLocation::id).toList());
        var all = query(ADMIN, LOCATIONS, "size", "100");
        assertPage(all, 0, 100, 24, 1, "id", defaultOrder.stream().map(ReadLocation::id).toList());
        for (int i = 0; i < defaultOrder.size(); i++) {
            var actual = all.data().get("content").get(i);
            var expected = defaultOrder.get(i);
            assertThat(actual.get("warehouseId").asLong()).isEqualTo(expected.warehouse);
            assertThat(actual.get("code").asString()).isEqualTo(expected.code);
            assertThat(actual.get("storageType").asString()).isEqualTo(expected.type.name());
            assertThat(actual.get("status").asString()).isEqualTo(expected.status.name());
            assertThat(actual.get("capacity").asInt()).isEqualTo(expected.capacity);
            assertThat(actual.get("usedCapacity").asInt()).isEqualTo(expected.used);
            assertThat(actual.get("remainingCapacity").asInt()).isEqualTo(expected.capacity - expected.used);
            assertThat(actual.get("warehouseCode").asString()).isNotBlank();
            assertThat(actual.get("warehouseName").asString()).isNotBlank();
        }

        for (String state : List.of("ACTIVE", "INACTIVE")) {
            long expected = state.equals("ACTIVE") ? f.chilled.id : f.inactive.id;
            assertPage(query(ADMIN, LOCATIONS, "warehouseId", Long.toString(f.source.warehouse),
                            "storageType", "CHILLED", "status", state),
                    0, 20, 1, 1, "id", List.of(expected));
        }
        for (long warehouse : List.of(f.foreign.warehouse, f.historical.warehouse)) {
            assertPage(query(ADMIN, LOCATIONS, "warehouseId", Long.toString(warehouse)),
                    0, 20, 0, 0, "id", List.of());
        }
        assertPage(query(FOREIGN, LOCATIONS), 0, 20, 1, 1, "id", List.of(f.foreign.id));
        for (String sort : List.of("id,desc", "capacity,desc", "usedCapacity,asc", "storageType,asc", "code,desc")) {
            java.util.Comparator<ReadLocation> comparator = switch (sort) {
                case "id,desc" -> java.util.Comparator.comparingLong(ReadLocation::id).reversed();
                case "capacity,desc" -> java.util.Comparator.comparingInt(ReadLocation::capacity).reversed();
                case "usedCapacity,asc" -> java.util.Comparator.comparingInt(ReadLocation::used);
                case "storageType,asc" -> java.util.Comparator.comparing(location -> location.type.name());
                default -> java.util.Comparator.comparing(ReadLocation::code).reversed();
            };
            var expected = f.locations.stream().sorted(comparator.thenComparingLong(ReadLocation::id))
                    .map(ReadLocation::id).toList();
            assertPage(query(ADMIN, LOCATIONS, "size", "30", "sort", sort), 0, 30, 24, 1, "id", expected);
        }
        error(query(ADMIN, LOCATIONS, "status", "DELETED"), 400, "INVALID_REQUEST");
        for (String sort : List.of("warehouse.name,asc", "capacity,sideways")) {
            error(query(ADMIN, LOCATIONS, "sort", sort), 400, "VALIDATION_FAILED");
        }
        error(query(ADMIN, LOCATIONS, "sort", "id,asc", "sort", "code,desc"), 400, "VALIDATION_FAILED");
        assertThat(readSnapshot()).isEqualTo(before);
    }

    @Test
    void readsLocationInventoryWithBoundariesQuantitiesAndMovementIds() throws Exception {
        var f = readFixture();
        var before = readSnapshot();
        String url = LOCATION_STOCK + f.source.id;
        var ordered = f.balances.stream().sorted(java.util.Comparator.comparing(ReadBalance::expiry)
                .thenComparingLong(ReadBalance::id)).toList();
        assertPaged(url, "inventoryBalanceId", ordered.stream().map(ReadBalance::id).toList());
        var expired = f.balances.get(0);
        var boundary = f.balances.get(1);
        for (var sample : List.of(expired, boundary)) {
            var response = query(ADMIN, url, "productId", Long.toString(sample.product),
                    "lotNumber", "  " + sample.lotNumber + " \t", "expirationFrom", sample.expiry.toString(),
                    "expirationTo", sample.expiry.toString(), "storageType", sample.type.name());
            assertPage(response, 0, 20, 1, 1, "inventoryBalanceId", List.of(sample.id));
            assertBalanceItem(response.data().get("content").get(0), sample, f.source);
        }
        var sameDay = ordered.stream().filter(row -> row.expiry.equals(boundary.expiry)).map(ReadBalance::id).toList();
        assertPage(query(ADMIN, url, "lotNumber", "  \t", "expirationFrom", boundary.expiry.toString(),
                        "expirationTo", boundary.expiry.toString()),
                0, 20, sameDay.size(), 1, "inventoryBalanceId", sameDay);
        var chilled = ordered.stream().filter(row -> row.type == StorageType.CHILLED).map(ReadBalance::id).toList();
        assertPage(query(ADMIN, url, "storageType", "CHILLED"), 0, 20, chilled.size(), 1, "inventoryBalanceId", chilled);
        assertPage(query(ADMIN, url, "productId", Long.toString(f.foreignStock.product)),
                0, 20, 0, 0, "inventoryBalanceId", List.of());
        assertPage(query(ADMIN, LOCATION_STOCK + f.chilled.id), 0, 20, 0, 0, "inventoryBalanceId", List.of());
        for (long invalid : List.of(f.foreign.id, f.deleted.id, f.historical.id, Long.MAX_VALUE)) {
            error(query(ADMIN, LOCATION_STOCK + invalid), 404, "NOT_FOUND");
        }
        error(query(ADMIN, url, "expirationFrom", f.day.plusDays(1).toString(), "expirationTo", f.day.toString()),
                400, "INVALID_REQUEST");
        error(query(ADMIN, url, "expirationFrom", "2026-02-30"), 400, "INVALID_REQUEST");
        error(query(ADMIN, url, "page", "-1"), 400, "VALIDATION_FAILED");
        assertThat(readSnapshot()).isEqualTo(before);
    }

    private void assertBalanceItem(JsonNode dto, ReadBalance sample, ReadLocation location) {
        assertThat(dto.get("inventoryLotId").asLong()).isEqualTo(sample.lot);
        assertThat(dto.get("lotNumber").asString()).isEqualTo(sample.lotNumber);
        assertThat(dto.get("productId").asLong()).isEqualTo(sample.product);
        assertThat(dto.get("expirationDate").asString()).isEqualTo(sample.expiry.toString());
        assertThat(dto.get("storageType").asString()).isEqualTo(sample.type.name());
        assertThat(dto.get("warehouseId").asLong()).isEqualTo(location.warehouse);
        assertThat(dto.get("locationId").asLong()).isEqualTo(location.id);
        assertThat(dto.get("locationCode").asString()).isEqualTo(location.code);
        assertThat(dto.get("availableQuantity").asInt()).isEqualTo(sample.available);
        assertThat(dto.get("allocatedQuantity").asInt()).isEqualTo(sample.allocated);
        assertThat(dto.get("quarantinedQuantity").asInt()).isEqualTo(sample.quarantined);
        assertThat(dto.get("totalQuantity").asLong()).isEqualTo((long) sample.available + sample.allocated + sample.quarantined);
        assertThat(dto.get("sku").asString()).isNotBlank();
        assertThat(dto.get("productName").asString()).isNotBlank();
        assertThat(dto.get("warehouseName").asString()).isNotBlank();
    }


    @Test
    void readsMovementHistoryWithDatesActorsNullsAndOrganizationScope() throws Exception {
        var f = readFixture();
        var before = readSnapshot();
        var ordered = f.movements.stream().sorted(java.util.Comparator.comparing(ReadMovement::date).reversed()
                .thenComparing(java.util.Comparator.comparingLong(ReadMovement::id).reversed())).toList();
        assertPaged(PATH, "id", ordered.stream().map(ReadMovement::id).toList());
        var day = f.day.toString();
        var onDay = ordered.stream().filter(m -> m.date.toLocalDate().equals(f.day)).map(ReadMovement::id).toList();
        assertPage(query(ADMIN, PATH, "requestedFrom", day, "requestedTo", day),
                0, 20, onDay.size(), (onDay.size() + 19) / 20, "id", onDay.subList(0, Math.min(20, onDay.size())));
        assertPage(query(ADMIN, PATH, "requestedFrom", day, "requestedTo", day, "page", "1"),
                1, 20, onDay.size(), 2, "id", onDay.subList(20, onDay.size()));
        error(query(ADMIN, PATH, "requestedFrom", f.day.plusDays(1).toString(), "requestedTo", day),
                400, "INVALID_REQUEST");
        error(query(ADMIN, PATH, "requestedTo", "2026-02-30"), 400, "INVALID_REQUEST");
        error(query(ADMIN, PATH, "page", "-1"), 400, "VALIDATION_FAILED");
        assertThat(query(ADMIN, PATH, "size", "100").status).isEqualTo(200);
        error(query(ADMIN, PATH, "size", "101"), 400, "VALIDATION_FAILED");

        for (String state : List.of("REQUESTED", "IN_PROGRESS", "COMPLETED", "CANCELLED")) {
            var expected = ordered.stream().filter(row -> row.phase.status.name().equals(state)).toList();
            var page = query(ADMIN, PATH, "status", state);
            assertPage(page, 0, 20, expected.size(), 1, "id", expected.stream().map(ReadMovement::id).toList());
            for (int i = 0; i < expected.size(); i++) {
                assertHistoryItem(page.data().get("content").get(i), expected.get(i));
            }
        }
        for (String actor : List.of(INBOUND, WORKER, ADMIN, "QUALITY_STAFF")) {
            long id = readAccounts.get(actor).id;
            var ids = ordered.stream().filter(m -> m.hasActor(actor)).map(ReadMovement::id).toList();
            assertPage(query(ADMIN, PATH, "userId", Long.toString(id)), 0, 20, ids.size(),
                    (ids.size() + 19) / 20, "id", ids.subList(0, Math.min(20, ids.size())));
            if (ids.size() > 20) {
                assertPage(query(ADMIN, PATH, "userId", Long.toString(id), "page", "1"),
                        1, 20, ids.size(), 2, "id", ids.subList(20, ids.size()));
            }
        }
        var sample = f.movements.get(2);
        var combined = ordered.stream().filter(m -> m.phase == ReadPhase.COMPLETE
                        && m.lot.product == sample.lot.product && m.date.toLocalDate().equals(f.day))
                .map(ReadMovement::id).toList();
        assertPage(query(ADMIN, PATH, "requestedFrom", day, "requestedTo", day,
                        "productId", Long.toString(sample.lot.product), "lotNumber", "   " + sample.lot.lotNumber + "  ",
                        "status", "COMPLETED", "userId", Long.toString(readAccounts.get(ADMIN).id)),
                0, 20, combined.size(), 1, "id", combined);
        assertPage(query(ADMIN, PATH, "lotNumber", "  "), 0, 20, 24, 2, "id",
                ordered.subList(0, 20).stream().map(ReadMovement::id).toList());
        assertPage(query(ADMIN, PATH, "userId", Long.toString(readAccounts.get(FOREIGN).id)),
                0, 20, 0, 0, "id", List.of());
        assertPage(query(ADMIN, PATH, "productId", Long.toString(f.foreignStock.product)),
                0, 20, 0, 0, "id", List.of());
        assertPage(query(FOREIGN, PATH), 0, 20, 1, 1, "id", List.of(f.foreignMovement));
        var historical = f.movements.getLast();
        var past = query(ADMIN, PATH, "productId", Long.toString(historical.lot.product));
        assertPage(past, 0, 20, 1, 1, "id", List.of(historical.id));
        assertHistoryItem(past.data().get("content").get(0), historical);
        assertThat(readSnapshot()).isEqualTo(before);
    }

    private void assertHistoryItem(JsonNode dto, ReadMovement row) {
        assertThat(dto.get("id").asLong()).isEqualTo(row.id);
        assertThat(dto.get("inventoryLotId").asLong()).isEqualTo(row.lot.lot);
        assertThat(dto.get("productId").asLong()).isEqualTo(row.lot.product);
        assertThat(dto.get("lotNumber").asString()).isEqualTo(row.lot.lotNumber);
        assertThat(dto.get("warehouseId").asLong()).isEqualTo(row.from.warehouse);
        assertThat(dto.get("warehouseName").asString()).isNotBlank();
        assertThat(dto.get("fromLocationCode").asString()).isEqualTo(row.from.code);
        assertThat(dto.get("fromLocationId").asLong()).isEqualTo(row.from.id);
        assertThat(dto.get("toLocationCode").asString()).isEqualTo(row.to.code);
        assertThat(dto.get("toLocationId").asLong()).isEqualTo(row.to.id);
        assertThat(dto.get("quantity").asInt()).isEqualTo(1);
        assertThat(dto.get("reason").asString()).isEqualTo("Read fixture");
        assertThat(dto.get("status").asString()).isEqualTo(row.phase.status.name());
        assertThat(LocalDateTime.parse(dto.get("requestedAt").asString())).isEqualTo(row.date);
        assertReadActor(dto, "requested", INBOUND);
        assertReadActor(dto, "started", row.phase == ReadPhase.REQUEST ? null : WORKER);
        assertReadActor(dto, "completed", row.phase == ReadPhase.COMPLETE ? ADMIN : null);
        if (row.phase == ReadPhase.AUTO) {
            assertNulls(dto, "cancelledById", "cancelledByName");
            assertThat(LocalDateTime.parse(dto.get("cancelledAt").asString())).isAfterOrEqualTo(row.date);
        } else {
            assertReadActor(dto, "cancelled", row.phase == ReadPhase.MANUAL ? "QUALITY_STAFF" : null);
        }
        if (row.phase == ReadPhase.MANUAL || row.phase == ReadPhase.AUTO) {
            assertThat(dto.get("cancelReason").asString()).isEqualTo(
                    row.phase == ReadPhase.MANUAL ? "MANUAL_CANCEL" : "INSUFFICIENT_CAPACITY");
        } else {
            assertNulls(dto, "cancelReason");
        }
    }

    private void assertReadActor(JsonNode dto, String stage, String actor) {
        if (actor == null) {
            assertNulls(dto, stage + "ById", stage + "ByName", stage + "At");
        } else {
            assertThat(dto.get(stage + "ById").asLong()).isEqualTo(readAccounts.get(actor).id);
            assertThat(dto.get(stage + "ByName").asString()).isEqualTo("Movement fixture");
            assertThat(LocalDateTime.parse(dto.get(stage + "At").asString())).isNotNull();
        }
    }

    @Test
    void readsAllThreeEndpointsWithCurrentRoleRules() throws Exception {
        var f = readFixture();
        var before = readSnapshot();
        var paths = List.of(LOCATIONS, LOCATION_STOCK + f.source.id, PATH);
        for (String path : paths) {
            assertThat(query(null, path).status).isEqualTo(401);
            for (String actor : List.of(ADMIN, INBOUND, WORKER, "OUTBOUND_STAFF", "QUALITY_STAFF", NO_ROLE)) {
                assertThat(query(actor, path).status).as("%s GET %s", actor, path).isEqualTo(200);
            }
        }
        assertThat(readSnapshot()).isEqualTo(before);
    }

    @Test
    void readsFullPagesWithoutPerRowSql() throws Exception {
        var f = readFixture();
        var before = readSnapshot();
        assertReadQueries("LOCATIONS", LOCATIONS, "storage_location", 2);
        assertReadQueries("LOCATION_STOCK", LOCATION_STOCK + f.source.id, "inventory_balance_tb", 2);
        assertReadQueries("MOVEMENTS", PATH, "inventory_movement_tb", 2);
        assertThat(readSnapshot()).isEqualTo(before);
    }

    private void assertReadQueries(String label, String path, String rootTable, int expectedRootStatements) throws Exception {
        var first = traceRead(path, 0);
        var last = traceRead(path, 1);
        assertThat(first.response.status).isEqualTo(200);
        assertThat(last.response.status).isEqualTo(200);
        assertThat(first.response.data().get("content").size()).isEqualTo(20);
        assertThat(last.response.data().get("content").size()).isEqualTo(4);
        var root = first.sql.stream().filter(sql -> sql.contains("from " + rootTable + " ")).toList();
        System.out.printf("MV_READ_SQL %s PAGE0 %d PAGE1 %d ROOT %d%n", label, first.sql.size(), last.sql.size(), root.size());
        assertThat(root).hasSize(expectedRootStatements);
        assertThat(root).filteredOn(sql -> sql.contains("count(")).hasSize(1);
        assertThat(first.sql.size()).isEqualTo(last.sql.size() + 1);
        assertThat(first.sql).hasSize(label.equals("LOCATION_STOCK") ? 3 : 2);
        if (label.equals("MOVEMENTS")) {
            assertThat(root.stream().filter(sql -> !sql.contains("count(")).findFirst().orElseThrow()).contains("left join user_tb");
        }
    }

    private TracedRead traceRead(String path, int page) throws Exception {
        var statements = new ArrayList<String>();
        MovementLocks.readSql.set(statements);
        try {
            return new TracedRead(query(ADMIN, path, "page", Integer.toString(page)), List.copyOf(statements));
        } finally {
            MovementLocks.readSql.remove();
        }
    }

    private void assertPaged(String path, String idField, List<Long> expected) throws Exception {
        var got = new ArrayList<Long>();
        for (int page = 0; page < 2; page++) {
            var response = query(ADMIN, path, "page", Integer.toString(page));
            assertPage(response, page, 20, 24, 2, idField, expected.subList(page * 20, Math.min((page + 1) * 20, 24)));
            response.data().get("content").forEach(row -> got.add(row.get(idField).asLong()));
        }
        assertThat(got).doesNotHaveDuplicates().containsExactlyElementsOf(expected);
    }

    private void assertPage(Response response, int page, int size, int total, int totalPages,
                            String idField, List<Long> ids) {
        assertThat(response.status).as("GET result (%s)", response.body.path("code")).isEqualTo(200);
        JsonNode data = response.data();
        assertThat(data.get("page").asInt()).isEqualTo(page);
        assertThat(data.get("size").asInt()).isEqualTo(size);
        assertThat(data.get("totalElements").asLong()).isEqualTo(total);
        assertThat(data.get("totalPages").asInt()).isEqualTo(totalPages);
        var actual = new ArrayList<Long>();
        data.get("content").forEach(row -> actual.add(row.get(idField).asLong()));
        assertThat(actual).containsExactlyElementsOf(ids);
    }

    private Response query(String actor, String path, String... params) throws Exception {
        var request = get(path);
        if (actor != null) {
            request.header(HttpHeaders.AUTHORIZATION, readTokens.get(actor));
        }
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        var response = mvc.perform(request).andReturn().getResponse();
        return new Response(response.getStatus(), json.readTree(response.getContentAsByteArray()), null, null);
    }

    private List<Object> readSnapshot() {
        return List.of(committedSnapshot(), jdbc.queryForList("select * from storage_location order by id"),
                jdbc.queryForList("select * from inventory_lot_tb order by id"),
                jdbc.queryForList("select * from product order by id"),
                jdbc.queryForList("select * from warehouse order by id"));
    }

    private record TracedRead(Response response, List<String> sql) {}


    private ReadFixture readFixture() {
        if (readFixture != null) {
            return readFixture;
        }
        readFixture = tx.execute(status -> {
            var day = LocalDate.now(ZoneId.of("Asia/Seoul")).minusDays(2);
            var main = readWarehouse(readOrgId, "READ-MAIN", InventoryStatus.ACTIVE);
            var second = readWarehouse(readOrgId, "READ-PEER", InventoryStatus.INACTIVE);
            var foreignWarehouse = readWarehouse(readForeignOrgId, "READ-FOREIGN", InventoryStatus.ACTIVE);
            var deletedWarehouse = readWarehouse(readOrgId, "READ-HISTORY", InventoryStatus.DELETED);
            var source = readLocation(main, "A", StorageType.AMBIENT, InventoryStatus.ACTIVE, 150, 79);
            var chilled = readLocation(main, "B", StorageType.CHILLED, InventoryStatus.ACTIVE, 30, 0);
            var inactive = readLocation(main, "C", StorageType.CHILLED, InventoryStatus.INACTIVE, 40, 0);
            var deleted = readLocation(main, "GONE", StorageType.AMBIENT, InventoryStatus.DELETED, 30, 0);
            var foreign = readLocation(foreignWarehouse, "A", StorageType.AMBIENT, InventoryStatus.ACTIVE, 30, 10);
            var foreignTo = readLocation(foreignWarehouse, "B", StorageType.AMBIENT, InventoryStatus.DELETED, 30, 0);
            var historical = readLocation(deletedWarehouse, "A", StorageType.AMBIENT, InventoryStatus.ACTIVE, 30, 0);
            var historicalTo = readLocation(deletedWarehouse, "B", StorageType.AMBIENT, InventoryStatus.DELETED, 30, 0);
            var ordered = new ArrayList<ReadLocation>(List.of(source, chilled, inactive));
            for (int i = 0; i < 20; i++) {
                ordered.add(readLocation(main, "S%02d".formatted(i), StorageType.AMBIENT, InventoryStatus.ACTIVE,
                        50 + i % 3, i + 1));
            }
            ordered.add(readLocation(second, "A", StorageType.AMBIENT, InventoryStatus.ACTIVE, 50, 0));

            var rows = new ArrayList<ReadBalance>();
            for (int i = 0; i < 24; i++) {
                LocalDate expiry = switch (i) {
                    case 0 -> day.minusDays(1);
                    case 1, 2 -> day;
                    default -> day.plusDays(1L + (i - 3) / 4);
                };
                StorageType type = i == 2 ? StorageType.CHILLED : StorageType.AMBIENT;
                var lot = readLot(readOrgId, "READ-" + i, type, InventoryStatus.ACTIVE, expiry);
                int available = i == 0 ? 0 : 7;
                int allocated = i == 0 ? 0 : 3;
                int quarantined = i == 0 ? 5 : 2;
                rows.add(readBalance(lot, source, available, allocated, quarantined));
            }
            var zeroLot = readLot(readOrgId, "READ-ZERO", StorageType.AMBIENT, InventoryStatus.ACTIVE, day);
            readBalance(zeroLot, source, 0, 0, 0);
            var foreignLot = readLot(readForeignOrgId, "READ-EXT", StorageType.AMBIENT, InventoryStatus.ACTIVE, day);
            readBalance(foreignLot, source, 8, 0, 0); // Cross-organization legacy row.
            var foreignStock = readBalance(foreignLot, foreign, 10, 0, 0);
            var historyLot = readLot(readOrgId, "READ-OLD", StorageType.AMBIENT, InventoryStatus.DELETED, day);
            var historyStock = new ReadBalance(0, historyLot.getId(), historyLot.getProduct().getId(),
                    historyLot.getLotNumber(), day, StorageType.AMBIENT, 0, 0, 0);

            var movements = new ArrayList<ReadMovement>();
            for (int i = 0; i < 24; i++) {
                LocalDateTime time = switch (i) {
                    case 0 -> day.atStartOfDay().minusNanos(1_000);
                    case 1 -> day.atStartOfDay();
                    case 2 -> day.plusDays(1).atStartOfDay().minusNanos(1_000);
                    case 3 -> day.plusDays(1).atStartOfDay();
                    default -> day.atTime(12, 0);
                };
                var phase = i == 23 ? ReadPhase.COMPLETE : ReadPhase.values()[i % ReadPhase.values().length];
                var stock = i == 23 ? historyStock : rows.get(i % 2);
                var from = i == 23 ? historical : source;
                var to = i == 23 ? historicalTo : ordered.get(3);
                long id = readMovement(stock, from, to, phase, time, INBOUND, WORKER, ADMIN, "QUALITY_STAFF");
                movements.add(new ReadMovement(id, stock, from, to, phase, time));
            }

            var combined = rows.get(0);
            var time = day.atTime(12, 0);
            readMovement(foreignStock, source, chilled, ReadPhase.REQUEST, time, INBOUND, WORKER, ADMIN, "QUALITY_STAFF");
            readMovement(combined, foreign, chilled, ReadPhase.REQUEST, time, INBOUND, WORKER, ADMIN, "QUALITY_STAFF");
            readMovement(combined, source, foreign, ReadPhase.REQUEST, time, INBOUND, WORKER, ADMIN, "QUALITY_STAFF");
            readMovement(combined, source, chilled, ReadPhase.REQUEST, time, FOREIGN, WORKER, ADMIN, "QUALITY_STAFF");
            readMovement(combined, source, chilled, ReadPhase.START, time, INBOUND, FOREIGN, ADMIN, "QUALITY_STAFF");
            readMovement(combined, source, chilled, ReadPhase.COMPLETE, time, INBOUND, WORKER, FOREIGN, "QUALITY_STAFF");
            readMovement(combined, source, chilled, ReadPhase.MANUAL, time, INBOUND, WORKER, ADMIN, FOREIGN);
            long foreignMovement = readMovement(foreignStock, foreign, foreignTo, ReadPhase.REQUEST, time,
                    FOREIGN, FOREIGN, FOREIGN, FOREIGN);
            return new ReadFixture(day, source, chilled, inactive, deleted, historical, foreign, foreignStock,
                    foreignMovement, List.copyOf(ordered), List.copyOf(rows), List.copyOf(movements));
        });
        return readFixture;
    }

    private Warehouse readWarehouse(long organization, String code, InventoryStatus status) {
        return persist(Warehouse.builder().organization(em.getReference(Organization.class, organization))
                .code(code).name("Read fixture warehouse").status(status).build());
    }

    private ReadLocation readLocation(Warehouse warehouse, String code, StorageType type,
                                      InventoryStatus status, int capacity, int used) {
        var location = persist(StorageLocation.builder().warehouse(warehouse).code(code).storageType(type)
                .status(status).capacity(capacity).usedCapacity(used).build());
        return new ReadLocation(location.getId(), warehouse.getId(), code, type, status, capacity, used);
    }

    private InventoryLot readLot(long org, String code, StorageType type, InventoryStatus status, LocalDate expiry) {
        var product = persist(Product.builder().organization(em.getReference(Organization.class, org)).sku(code)
                .name("Read fixture product").storageType(type).status(status).build());
        return persist(new InventoryLot(product, code, expiry.minusDays(15), expiry));
    }

    private ReadBalance readBalance(InventoryLot lot, ReadLocation location, int available, int allocated, int quarantined) {
        long id = balance(lot, em.getReference(StorageLocation.class, location.id), available, allocated, quarantined, 4);
        return new ReadBalance(id, lot.getId(), lot.getProduct().getId(), lot.getLotNumber(), lot.getExpirationDate(),
                lot.getProduct().getStorageType(), available, allocated, quarantined);
    }

    private long readMovement(ReadBalance balance, ReadLocation from, ReadLocation to, ReadPhase phase,
                              LocalDateTime requestedAt, String requester, String starter, String completer, String canceller) {
        var movement = InventoryMovement.builder().inventoryLot(em.getReference(InventoryLot.class, balance.lot))
                .fromLocation(em.getReference(StorageLocation.class, from.id))
                .toLocation(em.getReference(StorageLocation.class, to.id))
                .requestedBy(em.getReference(User.class, readAccounts.get(requester).id))
                .quantity(1).reason("Read fixture").requestedAt(requestedAt).build();
        if (phase != ReadPhase.REQUEST) {
            movement.start(em.getReference(User.class, readAccounts.get(starter).id), LocalDateTime.now());
        }
        switch (phase) {
            case COMPLETE -> movement.complete(em.getReference(User.class, readAccounts.get(completer).id), LocalDateTime.now());
            case MANUAL -> movement.cancel(em.getReference(User.class, readAccounts.get(canceller).id), LocalDateTime.now());
            case AUTO -> movement.autoCancel(MovementCancelReason.INSUFFICIENT_CAPACITY, LocalDateTime.now());
            case REQUEST, START -> { }
        }
        long id = persist(movement).getId();
        jdbc.update("update inventory_movement_tb set requested_at=? where id=?", requestedAt, id);
        return id;
    }

    private record ReadLocation(long id, long warehouse, String code, StorageType type,
                                InventoryStatus status, int capacity, int used) {}
    private record ReadBalance(long id, long lot, long product, String lotNumber, LocalDate expiry, StorageType type,
                               int available, int allocated, int quarantined) {}
    private record ReadMovement(long id, ReadBalance lot, ReadLocation from, ReadLocation to,
                                ReadPhase phase, LocalDateTime date) {
        boolean hasActor(String actor) {
            return actor.equals(INBOUND) || phase != ReadPhase.REQUEST && actor.equals(WORKER)
                    || phase == ReadPhase.COMPLETE && actor.equals(ADMIN)
                    || phase == ReadPhase.MANUAL && actor.equals("QUALITY_STAFF");
        }
    }
    private record ReadFixture(LocalDate day, ReadLocation source, ReadLocation chilled, ReadLocation inactive,
                               ReadLocation deleted, ReadLocation historical, ReadLocation foreign,
                               ReadBalance foreignStock, long foreignMovement, List<ReadLocation> locations,
                               List<ReadBalance> balances, List<ReadMovement> movements) {}
    private enum ReadPhase {
        REQUEST(InventoryMovementStatus.REQUESTED), START(InventoryMovementStatus.IN_PROGRESS),
        COMPLETE(InventoryMovementStatus.COMPLETED), MANUAL(InventoryMovementStatus.CANCELLED),
        AUTO(InventoryMovementStatus.CANCELLED);

        private final InventoryMovementStatus status;
        ReadPhase(InventoryMovementStatus status) {
            this.status = status;
        }
    }


    @Test
    @EnabledIfEnvironmentVariable(named = "MOVEMENT_POSTMAN_COLLECTION", matches = ".+")
    void readsNewEndpointsOverActualHttpWithPostman() throws Exception {
        var f = readFixture();
        var before = readSnapshot();
        var vars = new LinkedHashMap<String, Object>();
        vars.put("port", port);
        vars.put("password", password);
        vars.put(ADMIN, readAccounts.get(ADMIN).login);
        vars.put(NO_ROLE, readAccounts.get(NO_ROLE).login);
        vars.put("read_warehouse", f.source.warehouse);
        vars.put("read_source", f.source.id);
        vars.put("read_chilled", f.chilled.id);
        vars.put("read_inactive", f.inactive.id);
        vars.put("read_foreign_location", f.foreign.id);
        vars.put("read_foreign_warehouse", f.foreign.warehouse);
        vars.put("read_deleted", f.deleted.id);
        vars.put("read_date", f.day);
        vars.put("read_next_date", f.day.plusDays(1));
        vars.put("read_source_remaining", f.source.capacity - f.source.used);
        var sample = f.balances.get(1);
        vars.put("read_balance", sample.id);
        vars.put("read_product", sample.product);
        vars.put("read_lot", sample.lot);
        vars.put("read_lot_number", sample.lotNumber);
        vars.put("read_complete_actor", readAccounts.get(ADMIN).id);
        var complete = f.movements.get(2);
        vars.put("read_complete", complete.id);
        vars.put("read_complete_product", complete.lot.product);
        vars.put("read_complete_lot", complete.lot.lotNumber);
        vars.put("read_historical_product", f.movements.getLast().lot.product);
        vars.put("read_historical_move", f.movements.getLast().id);
        vars.put("read_foreign_actor", readAccounts.get(FOREIGN).id);
        vars.put("read_foreign_product", f.foreignStock.product);
        runPostman("Read queries", vars);
        assertThat(readSnapshot()).isEqualTo(before);
    }


    private Stock stock(long orgId) {
        return tx.execute(status -> {
            String tag = tag();
            var org = em.getReference(Organization.class, orgId);
            var warehouse = persist(Warehouse.builder().organization(org).code(tag).name("Movement fixture")
                    .status(InventoryStatus.ACTIVE).build());
            var from = location(warehouse, "FROM", 15);
            var to = location(warehouse, "TO", 10);
            var product = persist(Product.builder().organization(org).sku(tag).name("Movement fixture")
                    .storageType(StorageType.AMBIENT).status(InventoryStatus.ACTIVE).build());
            var today = LocalDate.now(ZoneId.of("Asia/Seoul"));
            var lot = persist(new InventoryLot(product, tag, today.minusDays(10), today.plusDays(10)));
            long balanceId = balance(lot, from, 10, 3, 2, 7);
            return new Stock(warehouse.getId(), product.getId(), lot.getId(), from.getId(), to.getId(), balanceId);
        });
    }

    private StorageLocation location(Warehouse warehouse, String code, int used) {
        return persist(StorageLocation.builder().warehouse(warehouse).code(code).storageType(StorageType.AMBIENT)
                .status(InventoryStatus.ACTIVE).capacity(20).usedCapacity(used).build());
    }

    private long balance(InventoryLot lot, StorageLocation location, int available, int allocated,
                         int quarantined, long version) {
        var balance = persist(InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build());
        jdbc.update("""
                update inventory_balance_tb
                set available_quantity=?, allocated_quantity=?, quarantined_quantity=?, version=? where id=?
                """, available, allocated, quarantined, version, balance.getId());
        return balance.getId();
    }

    private void expiration(Stock stock, int days) {
        jdbc.update("update inventory_lot_tb set expiration_date=? where id=?",
                LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(days), stock.lot);
    }

    private void changeLocation(long id, String column, Object value) {
        jdbc.update("update storage_location set " + column + "=? where id=?", value, id);
    }

    private <T> T persist(T entity) {
        em.persist(entity);
        return entity;
    }

    private Map<String, Object> body(Stock stock) {
        return new LinkedHashMap<>(Map.of("inventoryLotId", stock.lot, "fromLocationId", stock.from,
                "toLocationId", stock.to, "quantity", 10, "reason", "Fixture movement"));
    }

    private Response send(String actor, String path, Map<String, Object> body) throws Exception {
        var request = post(path);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        if (actor != null) {
            request.header(HttpHeaders.AUTHORIZATION, tokens.get(actor));
        }
        var before = LocalDateTime.now(ZoneId.of("Asia/Seoul"));
        var result = mvc.perform(request).andReturn().getResponse();
        return new Response(result.getStatus(), json.readTree(result.getContentAsByteArray()), before, LocalDateTime.now(ZoneId.of("Asia/Seoul")));
    }

    private Response create(String actor, Stock stock) throws Exception {
        var result = send(actor, PATH, body(stock));
        assertThat(result.status).as("create movement for %s (code %s)", actor, result.body.path("code")).isEqualTo(201);
        assertThat(result.data().get("status").asString()).isEqualTo("REQUESTED");
        return result;
    }

    private Response transition(String actor, long id, String action) throws Exception {
        return send(actor, PATH + "/" + id + "/" + action, null);
    }

    private void rejectTransition(String actor, long id, String action, int http, String code) throws Exception {
        var before = writes();
        error(transition(actor, id, action), http, code);
        assertThat(writes()).isEqualTo(before);
    }

    private void error(Response result, int http, String code) {
        assertThat(result.status).as("HTTP status for %s (actual code %s)", code, result.body.path("code")).isEqualTo(http);
        assertThat(result.body.path("code").asString()).isEqualTo(code);
    }

    private void assertIds(JsonNode data, Stock stock) {
        assertThat(data.get("inventoryLotId").asLong()).isEqualTo(stock.lot);
        assertThat(data.get("fromLocationId").asLong()).isEqualTo(stock.from);
        assertThat(data.get("toLocationId").asLong()).isEqualTo(stock.to);
        assertThat(data.get("quantity").asInt()).isEqualTo(10);
    }

    private void actorTime(Response result, long id, String stage, String actor) {
        actorTime(result, id, stage, actor, true);
    }

    private void actorTime(Response result, long id, String stage, String actor, boolean verifyRequestWindow) {
        long actorId = accounts.get(actor).id;
        assertThat(result.data().get(stage + "ById").asLong()).isEqualTo(actorId);
        assertThat(row(id).get(stage + "_by")).isEqualTo(actorId);
        var timestamp = LocalDateTime.parse(result.data().get(stage + "At").asString());
        assertThat(jdbc.queryForObject("select " + stage + "_at from inventory_movement_tb where id=?",
                LocalDateTime.class, id)).isEqualTo(timestamp);
        if (verifyRequestWindow && result.before != null) {
            assertThat(timestamp.plusNanos(999)).isAfterOrEqualTo(result.before);
            assertThat(timestamp).isBeforeOrEqualTo(result.after);
        }
    }

    private void manualCancellation(long id) {
        assertThat(row(id)).containsEntry("status", "CANCELLED").containsEntry("cancel_reason", "MANUAL_CANCEL");
    }

    private void assertNulls(JsonNode data, String... fields) {
        for (String field : fields) {
            assertThat(data.path(field).isNull()).as("JSON field %s is explicitly null", field).isTrue();
        }
    }

    private void assertDbNulls(long id, String... columns) {
        var saved = row(id);
        for (String column : columns) {
            assertThat(saved).containsEntry(column, null);
        }
    }

    private void audit(long id, Audit... expected) {
        assertThat(jdbc.query("""
                        select action,user_id,organization_id,created_at,change_summary from audit_log_tb
                        where target_type='INVENTORY_MOVEMENT' and target_id=? order by id
                        """, (rs, index) -> {
                    assertThat(rs.getTimestamp("created_at")).isNotNull();
                    assertThat(rs.getString("change_summary")).isNotBlank();
                    return new Audit(rs.getString("action"), rs.getLong("user_id"), rs.getLong("organization_id"));
                }, id)).containsExactly(expected);
    }

    private Audit event(String action, String actor) {
        return new Audit("INVENTORY_MOVEMENT_" + action, accounts.get(actor).id, actor.equals(FOREIGN) ? foreignOrgId : orgId);
    }

    private Map<String, Object> row(long id) {
        return jdbc.queryForMap("select * from inventory_movement_tb where id=?", id);
    }

    private List<Object> inventory() {
        return List.of(
                jdbc.queryForList("""
                        select id,available_quantity,allocated_quantity,quarantined_quantity,version
                        from inventory_balance_tb order by id
                        """),
                jdbc.queryForList("select id,used_capacity from storage_location order by id"),
                jdbc.queryForObject("select count(*) from inventory_transaction_tb", Long.class));
    }

    private List<Object> writes() {
        return List.of(inventory(), jdbc.queryForList("select * from inventory_movement_tb order by id"),
                jdbc.queryForList("select * from audit_log_tb where target_type='INVENTORY_MOVEMENT' order by id"));
    }

    private static String tag() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    public static class MovementLocks implements StatementInspector {
        private static final ThreadLocal<List<String>> readSql = new ThreadLocal<>();
        private static volatile CountDownLatch arrivals;

        @Override
        public String inspect(String sql) {
            var active = arrivals;
            String normalized = sql.toLowerCase(Locale.ROOT);
            var statements = readSql.get();
            if (statements != null) {
                statements.add(normalized.replaceAll("\\s+", " "));
            }
            if (active != null && normalized.contains("inventory_movement_tb") && normalized.contains("for update")) {
                active.countDown();
            }
            return sql;
        }
    }

    private record Account(long id, String login) {}
    private record Stock(long warehouse, long product, long lot, long from, long to, long balance) {}
    private record Audit(String action, long user, long org) {}
    private record Response(int status, JsonNode body, LocalDateTime before, LocalDateTime after) {
        JsonNode data() {
            return body.get("data");
        }

        long id() {
            return data().get("id").asLong();
        }
    }

    private enum Race { START_START, CANCEL_CANCEL, START_CANCEL }

    private enum Changed {
        STOCK(409, "INSUFFICIENT_STOCK"), SPACE(409, "INVALID_STATE"),
        LOCATION(404, "NOT_FOUND"), EXPIRATION(409, "INVALID_STATE");

        final int http;
        final String code;

        Changed(int http, String code) {
            this.http = http;
            this.code = code;
        }
    }

    private enum BadRequest {
        SAME_LOCATION(400, "INVALID_REQUEST"), DIFFERENT_WAREHOUSES(400, "INVALID_REQUEST"),
        ZERO, NEGATIVE, MISSING_LOT, MISSING_FROM, MISSING_TO, MISSING_QUANTITY,
        MISSING_REASON, BLANK_REASON, LONG_REASON,
        WRONG_FROM_TYPE(400, "INVALID_REQUEST"), WRONG_TO_TYPE(400, "INVALID_REQUEST"),
        INACTIVE_WAREHOUSE(409, "INVALID_STATE"), DELETED_WAREHOUSE(404, "NOT_FOUND"),
        INACTIVE_FROM(409, "INVALID_STATE"), INACTIVE_TO(409, "INVALID_STATE"),
        DELETED_FROM(404, "NOT_FOUND"), DELETED_TO(404, "NOT_FOUND"),
        DELETED_PRODUCT(404, "NOT_FOUND"), EXPIRED(409, "INVALID_STATE"),
        INSUFFICIENT_AVAILABLE(409, "INSUFFICIENT_STOCK"), INSUFFICIENT_SPACE(409, "INVALID_STATE"),
        MISSING_FROM_BALANCE(404, "NOT_FOUND"), FOREIGN_LOT(404, "NOT_FOUND"),
        FOREIGN_FROM(404, "NOT_FOUND"), FOREIGN_TO(404, "NOT_FOUND");

        final int http;
        final String code;

        BadRequest() {
            this(400, "VALIDATION_FAILED");
        }

        BadRequest(int http, String code) {
            this.http = http;
            this.code = code;
        }
    }
}
