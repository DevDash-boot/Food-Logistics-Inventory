package com.foodlogistics.inventory.domain;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ActiveProfiles("local")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "spring.jpa.hibernate.ddl-auto=validate"})
@EnabledIfEnvironmentVariable(named = "POLICY_MYSQL_PASSWORD", matches = ".+")
class ProductPolicyMySqlTest {
    private static final String HOST = "jdbc:mysql://127.0.0.1:46327/";
    private static final String OPTIONS = "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Seoul";
    private static final String PRE_ISSUE_FIVE_VERSION = "20261218.3";
    private static final String PRODUCT = "insert into product(organization_id,sku,name,storage_type,status,category_group) "
            + "select id, ?, 'Fixture', 'AMBIENT', 'ACTIVE', 'UNCATEGORIZED' from organization_tb where name='PolicyFixture'";

    @DynamicPropertySource
    static void prepare(DynamicPropertyRegistry registry) throws SQLException {
        String pwd = System.getenv("POLICY_MYSQL_PASSWORD");
        String schema = "policy_" + UUID.randomUUID().toString().replace("-", "");
        try (var c = DriverManager.getConnection(HOST + OPTIONS, "root", pwd);
             var statement = c.createStatement()) {
            statement.execute("create database " + schema);
        }
        String url = HOST + schema + OPTIONS;
        Flyway.configure().dataSource(url, "root", pwd).target(PRE_ISSUE_FIVE_VERSION).load().migrate();
        try (var c = DriverManager.getConnection(url, "root", pwd);
             var sql = c.createStatement(); var insert = c.prepareStatement(PRODUCT)) {
            sql.executeUpdate("insert into organization_tb(name,status) values ('PolicyFixture','ACTIVE')");
            insert.setString(1, "BEFORE");
            assertThat(insert.executeUpdate()).isOne();
        }
        registry.add("spring.datasource.url", () -> url);
        registry.add("spring.datasource.username", () -> "root");
        registry.add("spring.datasource.password", () -> pwd);
    }

    @Test
    void upgradeAndDefaults(@Autowired JdbcTemplate jdbc, @Autowired Environment env) {
        assertThat(env.getActiveProfiles()).contains("local");
        assertThat(env.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
        assertThat(jdbc.queryForObject("select count(*) from flyway_schema_history where success=1 "
                + "and script='V20261218_5__add_product_expiration_policy.sql'", Integer.class)).isOne();
        assertThat(jdbc.update(PRODUCT, "AFTER")).isOne();
        assertThat(jdbc.queryForObject("select count(*) from product where sku in ('BEFORE','AFTER') "
                + "and imminent_days=7 and min_shippable_days=1", Integer.class)).isEqualTo(2);
    }

    @Test
    void databaseConstraints(@Autowired JdbcTemplate jdbc) throws SQLException {
        try (var connection = jdbc.getDataSource().getConnection(); var sql = connection.createStatement()) {
            for (String column : new String[]{"imminent_days", "min_shippable_days"}) {
                String update = "update product set " + column + "=";
                assertThat(assertThrows(SQLException.class,
                        () -> sql.executeUpdate(update + "-1 where sku='BEFORE'")).getErrorCode()).isEqualTo(3819);
                assertThat(assertThrows(SQLException.class,
                        () -> sql.executeUpdate(update + "null where sku='BEFORE'")).getErrorCode()).isEqualTo(1048);
            }
        }
    }
}
