package com.foodlogistics.inventory.domain;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.RoleCode;
import com.foodlogistics.account.user.RoleRepository;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRole;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.subscription.billing.BillingKey;
import com.foodlogistics.subscription.billing.Subscription;
import com.foodlogistics.subscription.plan.SubscriptionPlan;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:masterDataCodeApi",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureMockMvc
class MasterDataCodeApiTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired EntityManager em;
    @Autowired PasswordEncoder encoder;
    @Autowired RoleRepository roles;
    @Autowired TransactionTemplate tx;

    private Tenant first;
    private Tenant second;

    @BeforeEach
    void createTenants() throws Exception {
        String key = UUID.randomUUID().toString().substring(0, 12);
        String password = UUID.randomUUID().toString().substring(0, 12);
        List<Long> organizations = tx.execute(status -> {
            var plan = SubscriptionPlan.create("MD-" + key, "Master data test", BigDecimal.TEN, "KRW");
            em.persist(plan);
            return List.of(createAdmin(key + "-a", password, plan), createAdmin(key + "-b", password, plan));
        });
        first = new Tenant(organizations.get(0), login(key + "-a", password));
        second = new Tenant(organizations.get(1), login(key + "-b", password));
    }

    @ParameterizedTest
    @EnumSource(OrganizationCode.class)
    void organizationCodeIsScopedAndRemainsReservedAfterDeletion(OrganizationCode entity)
            throws Exception {
        long id = send(first, post(entity.path), entity.body("CODE"), 201).get("id").asLong();
        var before = rows(entity.table, "organization_id", first.id);

        send(first, post(entity.path), entity.body("CODE"), 409);
        send(second, post(entity.path), entity.body("CODE"), 201);

        assertThat(rows(entity.table, "organization_id", first.id)).isEqualTo(before);
        assertThat(rows(entity.table, "organization_id", second.id)).hasSize(1);

        send(first, delete(entity.path + "/{id}", id), null, 204);
        var deleted = rows(entity.table, "organization_id", first.id);
        assertThat(deleted).hasSize(1);
        assertThat(deleted.getFirst()).containsEntry("STATUS", "DELETED");
        send(first, post(entity.path), entity.body("CODE"), 409);
        assertThat(rows(entity.table, "organization_id", first.id)).isEqualTo(deleted);
    }

    @ParameterizedTest
    @EnumSource(OrganizationCode.class)
    void surroundingWhitespaceDoesNotAllowDuplicateOrganizationCode(OrganizationCode entity) throws Exception {
        send(first, post(entity.path), entity.body("CODE"), 201);
        var before = rows(entity.table, "organization_id", first.id);

        send(first, post(entity.path), entity.body("  CODE  "), 409);

        assertThat(rows(entity.table, "organization_id", first.id)).isEqualTo(before);
    }

    @Test
    void locationCodeIsScopedToWarehouseAndConflictingEditsLeaveRowsUnchanged() throws Exception {
        long firstWarehouse = warehouse(first, "FIRST");
        long secondWarehouse = warehouse(first, "SECOND");
        long foreignWarehouse = warehouse(second, "FIRST");
        String path = "/api/warehouses/" + firstWarehouse + "/locations";
        long id = createLocation(first, firstWarehouse, "A");
        long otherId = createLocation(first, firstWarehouse, "B");
        var before = rows("storage_location", "warehouse_id", firstWarehouse);

        send(first, post(path), locationBody("A"), 409);
        send(first, post(path), locationBody("  A  "), 409);
        createLocation(first, secondWarehouse, "A");
        createLocation(second, foreignWarehouse, "A");
        String update = "/api/storage-locations/{id}?warehouseId={warehouseId}";
        send(first, patch(update, otherId, firstWarehouse), Map.of("code", " A ", "active", false), 409);
        assertThat(rows("storage_location", "warehouse_id", firstWarehouse)).isEqualTo(before);
        send(first, patch(update, otherId, firstWarehouse), Map.of("code", " B "), 200);
        assertThat(rows("storage_location", "warehouse_id", firstWarehouse)).isEqualTo(before);

        send(first, delete(update, id, firstWarehouse), null, 204);
        var deleted = rows("storage_location", "warehouse_id", firstWarehouse);
        assertThat(deleted).hasSize(2);
        assertThat(deleted.getFirst()).containsEntry("STATUS", "DELETED");
        send(first, post(path), locationBody("A"), 409);
        assertThat(rows("storage_location", "warehouse_id", firstWarehouse)).isEqualTo(deleted);
    }

    @Test
    void categoryPageCountsOnlyVisibleProductsAndKeepsProductsWithoutDetail() throws Exception {
        var category = Map.<String, Object>of("categoryGroup", "DAIRY", "name", "Shared");
        long detail = send(first, post("/api/product-categories"), category, 201).get("id").asLong();
        long foreignDetail = send(second, post("/api/product-categories"), category, 201).get("id").asLong();
        String insert = """
                insert into product (organization_id, sku, name, storage_type, status,
                                     category_group, product_category_id, imminent_days, min_shippable_days)
                values (?, ?, 'Same name', 'CHILLED', ?, 'DAIRY', ?, 7, 1)
                """;
        db.update(insert, first.id, "GROUP-ONLY", "INACTIVE", null);
        for (int index = 0; index < 20; index++) {
            db.update(insert, first.id, "ITEM-" + index, "ACTIVE", detail);
        }
        db.update(insert, first.id, "DELETED", "DELETED", detail);
        db.update(insert, second.id, "FOREIGN", "ACTIVE", foreignDetail);

        var firstPage = send(first, get("/api/products").param("categoryGroup", "DAIRY"), null, 200);
        assertThat(firstPage.get("totalElements").asInt()).isEqualTo(21);
        assertThat(firstPage.get("totalPages").asInt()).isEqualTo(2);
        assertThat(firstPage.get("content").size()).isEqualTo(20);
        for (int index = 0; index < 20; index++) {
            var row = firstPage.get("content").get(index);
            assertThat(row.get("sku").asString()).isEqualTo("ITEM-" + (19 - index));
            assertThat(row.get("categoryName").asString()).isEqualTo("Shared");
        }

        var secondPage = send(first, get("/api/products").param("categoryGroup", "DAIRY").param("page", "1"),
                null, 200);
        assertThat(secondPage.get("totalElements").asInt()).isEqualTo(21);
        assertThat(secondPage.get("content").size()).isEqualTo(1);
        var groupOnly = secondPage.get("content").get(0);
        assertThat(groupOnly.get("sku").asString()).isEqualTo("GROUP-ONLY");
        assertThat(groupOnly.path("categoryId").isNull()).isTrue();

        var foreignPage = send(first, get("/api/products").param("categoryId", Long.toString(foreignDetail)),
                null, 200);
        assertThat(foreignPage.get("totalElements").asInt()).isZero();
        assertThat(foreignPage.get("content").size()).isZero();
    }

    private Long createAdmin(String login, String password, SubscriptionPlan plan) {
        var org = new Organization(login);
        em.persist(org);
        var user = new User(null, login, encoder.encode(password), "Tester", org, UserStatus.ACTIVE);
        em.persist(user);
        em.persist(new UserRole(user, roles.findByRoleCode(RoleCode.ORG_ADMIN)));
        var billingKey = BillingKey.create(org, "fixture-" + login, "Test card");
        em.persist(billingKey);
        var subscription = Subscription.create(org, plan, billingKey);
        subscription.activate(LocalDateTime.now());
        em.persist(subscription);
        return org.getId();
    }

    private String login(String login, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("loginId", login, "password", password))))
                .andExpect(status().isOk()).andReturn().getResponse().getHeader(HttpHeaders.AUTHORIZATION);
    }

    private long warehouse(Tenant tenant, String code) throws Exception {
        return send(tenant, post("/api/warehouses"), OrganizationCode.WAREHOUSE.body(code), 201)
                .get("id").asLong();
    }

    private long createLocation(Tenant tenant, long warehouseId, String code) throws Exception {
        return send(tenant, post("/api/warehouses/{id}/locations", warehouseId), locationBody(code), 201)
                .get("id").asLong();
    }

    private Map<String, Object> locationBody(String code) {
        return Map.of("code", code, "storageType", "CHILLED", "capacity", 100);
    }

    private JsonNode send(Tenant tenant, MockHttpServletRequestBuilder request, Map<String, Object> body,
                          int expectedStatus) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, tenant.authorization);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        var response = mvc.perform(request).andExpect(status().is(expectedStatus)).andReturn().getResponse();
        return response.getContentAsByteArray().length == 0
                ? null : json.readTree(response.getContentAsByteArray()).path("data");
    }

    private List<Map<String, Object>> rows(String table, String scope, long id) {
        return db.queryForList("select * from " + table + " where " + scope + " = ? order by id", id);
    }

    private record Tenant(long id, String authorization) {}

    private enum OrganizationCode {
        PRODUCT("product", "/api/products"),
        SUPPLIER("supplier", "/api/suppliers"),
        WAREHOUSE("warehouse", "/api/warehouses");

        private final String table;
        private final String path;

        OrganizationCode(String table, String path) {
            this.table = table;
            this.path = path;
        }

        Map<String, Object> body(String code) {
            return this == PRODUCT ? Map.of("sku", code, "name", "Test product", "storageType", "CHILLED")
                    : Map.of("code", code, "name", "Test " + table);
        }
    }
}
