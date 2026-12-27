package com.foodlogistics.inventory.domain;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.*;
import com.foodlogistics.inventory.domain.category.ProductCategory;
import com.foodlogistics.inventory.domain.category.ProductCategoryGroup;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.subscription.billing.BillingKey;
import com.foodlogistics.subscription.billing.Subscription;
import com.foodlogistics.subscription.plan.SubscriptionPlan;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1", "spring.datasource.url=jdbc:h2:mem:policyApi", "spring.flyway.enabled=false"})
@EnabledIfEnvironmentVariable(named = "POLICY_COLLECTION", matches = ".+")
class ProductPolicyApiTest {
    @Autowired EntityManager em;
    @Autowired PasswordEncoder encoder;
    @Autowired RoleRepository roles;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate db;
    @LocalServerPort int port;

    private Organization admin(String key, String password, SubscriptionPlan plan) {
        var org = new Organization("Policy" + key);
        em.persist(org);
        var user = new User(null, "policy-" + key, encoder.encode(password), "Tester", org, UserStatus.ACTIVE);
        em.persist(user);
        em.persist(new UserRole(user, roles.findByRoleCode(RoleCode.ORG_ADMIN)));
        var billingKey = BillingKey.create(org, "policy-fixture-" + key, "Test card");
        em.persist(billingKey);
        var subscription = Subscription.create(org, plan, billingKey);
        subscription.activate(LocalDateTime.now());
        em.persist(subscription);
        return org;
    }

    private void stored(String sku, int imminent, int minimum) {
        assertThat(db.<int[]>queryForObject("select imminent_days, min_shippable_days from product where sku=?",
                (rs, row) -> new int[]{rs.getInt(1), rs.getInt(2)}, sku))
                .as(sku).containsExactly(imminent, minimum);
    }

    @Test
    void postmanAndDatabase() throws Exception {
        String password = UUID.randomUUID().toString().substring(0, 12);
        Long category = tx.execute(status -> {
            var plan = SubscriptionPlan.create("POLICY_TEST", "Policy fixture", BigDecimal.valueOf(1000), "KRW");
            em.persist(plan);
            var org = admin("a", password, plan);
            admin("b", password, plan);
            var dairy = ProductCategory.builder().organization(org).categoryGroup(ProductCategoryGroup.DAIRY)
                    .name("Dairy").build();
            em.persist(dairy);
            for (int i = 0; i < 15; i++) {
                em.persist(Product.builder().organization(org).sku("BASE" + i).name("Base" + i)
                        .storageType(StorageType.AMBIENT).build());
            }
            return dairy.getId();
        });
        var process = new ProcessBuilder("postman", "collection", "run", System.getenv("POLICY_COLLECTION"),
                "--env-var", "port=" + port, "--env-var", "pwd=" + password, "--env-var", "category=" + category,
                "--ignore-redirects", "--no-report-events").redirectErrorStream(true).start();
        try (var lines = process.inputReader().lines()) {
            lines.map(String::strip).filter(s -> s.matches(".*POL_[a-zA-Z0-9_]+")
                    || s.matches("[|] +(requests|assertions) +[|] +[0-9]+ +[|] +[0-9]+ +[|]"))
                    .forEach(System.out::println);
        }
        assertThat(process.waitFor()).isZero();
        stored("DEFAULT", 7, 1);
        stored("NULLS", 7, 1);
        stored("ONE", 11, 1);
        stored("TWO", 7, 5);
        stored("ZERO", 0, 0);
        stored("CUSTOM", 9, 2);
        assertThat(db.queryForObject("select count(*) from product", Integer.class)).isEqualTo(21);
    }
}
