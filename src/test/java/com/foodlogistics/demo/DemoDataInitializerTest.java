package com.foodlogistics.demo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("local")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:demodata",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "app.demo-data.enabled=true"
})
class DemoDataInitializerTest {

    @Autowired DemoDataInitializer initializer;
    @Autowired JdbcTemplate jdbc;

    @Test
    void 시연용_요청과_피킹_작업을_만든다() {
        assertThat(count("select count(*) from outbound_order_tb")).isEqualTo(5);
        assertThat(count("select count(*) from outbound_order_tb where status = 'ALLOCATED'")).isEqualTo(3);
        assertThat(count("select count(*) from outbound_order_tb where status = 'WAITING_STOCK'")).isEqualTo(1);
        assertThat(count("select count(*) from picking_task_tb where status = 'PENDING'")).isEqualTo(3);
    }

    @Test
    void 재고_수량과_거래_이력이_맞는다() {
        // 적치 410개 중 할당 75개
        assertThat(count("select sum(available_quantity) from inventory_balance_tb")).isEqualTo(335);
        assertThat(count("select sum(allocated_quantity) from inventory_balance_tb")).isEqualTo(75);
        assertThat(count("select sum(available_delta) from inventory_transaction_tb")).isEqualTo(335);
        assertThat(count("select sum(allocated_delta) from inventory_transaction_tb")).isEqualTo(75);
        // 우유 40개는 유통기한 빠른 LOT 30개와 다음 LOT 10개
        assertThat(jdbc.queryForList(
                "select allocated_quantity from inventory_balance_tb order by id limit 2", Integer.class))
                .containsExactly(30, 10);
    }

    @Test
    void 적치_작업을_남기지_않는다() {
        assertThat(count("select count(*) from putaway_task_tb")).isEqualTo(4);
        assertThat(count("select count(*) from putaway_task_tb where status <> 'COMPLETED'")).isZero();
        assertThat(count("select count(*) from inbound_order_tb where status <> 'COMPLETED'")).isZero();
    }

    @Test
    void 다시_실행해도_중복_생성하지_않는다() {
        initializer.run();

        assertThat(count("select count(*) from outbound_order_tb")).isEqualTo(5);
        assertThat(count("select count(*) from user_tb where login_id like 'demo-%'")).isEqualTo(2);
    }

    private int count(String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }
}
