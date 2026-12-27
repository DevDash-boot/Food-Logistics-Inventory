package com.foodlogistics.inventory.domain;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@EnabledIfEnvironmentVariable(named = "WMS5_UPGRADE_URL", matches = "jdbc:mysql://127[.]0[.]0[.]1:46327/wms_upgrade[?].+")
class ProductPolicyMainUpgradeTest {
    @Test
    void mainSchemaUpgradesWithExactlyTheTwoIssueFiveMigrations() throws SQLException {
        String url = System.getenv("WMS5_UPGRADE_URL");
        String password = System.getenv("POLICY_MYSQL_PASSWORD");
        var main = Flyway.configure().dataSource(url, "root", password).target("20261218.3").load();
        assertThat(main.migrate().migrationsExecuted).isEqualTo(18);

        try (var connection = DriverManager.getConnection(url, "root", password);
             var sql = connection.createStatement()) {
            sql.executeUpdate("insert into organization_tb(name,status) values ('UpgradeFixture','ACTIVE')");
            assertThat(sql.executeUpdate("""
                    insert into product(organization_id,sku,name,storage_type,status,category_group)
                    select id,'UPGRADE-BEFORE','Fixture','AMBIENT','ACTIVE','UNCATEGORIZED'
                    from organization_tb where name='UpgradeFixture'
                    """)).isOne();
        }

        // 이후 이슈의 마이그레이션을 제외하고 #5의 두 버전만 검증한다.
        var current = Flyway.configure().dataSource(url, "root", password).target("20261218.5").load();
        var upgrade = current.migrate();
        assertThat(upgrade.migrationsExecuted).isEqualTo(2);
        assertThat(upgrade.migrations).extracting(item -> item.version)
                .containsExactly("20261218.4", "20261218.5");
        current.validate();
        assertThat(current.migrate().migrationsExecuted).isZero();

        try (var connection = DriverManager.getConnection(url, "root", password);
             var sql = connection.createStatement()) {
            try (var row = sql.executeQuery("""
                    select imminent_days,min_shippable_days from product where sku='UPGRADE-BEFORE'
                    """)) {
                assertThat(row.next()).isTrue();
                assertThat(row.getInt("imminent_days")).isEqualTo(7);
                assertThat(row.getInt("min_shippable_days")).isOne();
            }
            for (String table : List.of("inventory_balance_tb", "inventory_transaction_tb")) {
                try (var rows = sql.executeQuery("select count(*) from " + table)) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getInt(1)).isZero();
                }
            }
            for (String column : List.of("imminent_days", "min_shippable_days")) {
                String update = "update product set " + column + "=";
                assertThat(assertThrows(SQLException.class,
                        () -> sql.executeUpdate(update + "-1 where sku='UPGRADE-BEFORE'")).getErrorCode())
                        .isEqualTo(3819);
                assertThat(assertThrows(SQLException.class,
                        () -> sql.executeUpdate(update + "null where sku='UPGRADE-BEFORE'")).getErrorCode())
                        .isEqualTo(1048);
            }
        }
        System.out.println("PUTAWAY_UPGRADE main=18 issue5=2 repeat=0 defaults=7,1 constraints=pass");
    }
}
