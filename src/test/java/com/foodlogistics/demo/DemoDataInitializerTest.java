package com.foodlogistics.demo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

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

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    private static final LocalDate TODAY = LocalDate.now(ZONE);

    // 당일 출고 마감이 지난 저녁에도 만들어지는지 확인하는 고정 시각
    @TestConfiguration
    static class EveningClock {
        @Bean
        @Primary
        Clock eveningClock() {
            return Clock.fixed(TODAY.atTime(20, 0).atZone(ZONE).toInstant(), ZONE);
        }
    }

    @Autowired DemoDataInitializer initializer;
    @Autowired JdbcTemplate jdbc;

    @Test
    void 입고_출고_반품_재고를_목표_건수만큼_만든다() {
        assertThat(count("select count(*) from inbound_order_tb")).isEqualTo(123);
        assertThat(count("select count(*) from outbound_order_tb")).isEqualTo(203);
        assertThat(count("select count(*) from return_order_tb")).isEqualTo(100);
        assertThat(count("select count(*) from inventory_balance_tb")).isGreaterThanOrEqualTo(100);
    }

    @Test
    void 출고_상태가_단계별로_나뉜다() {
        assertThat(orders("SHIPPED")).isEqualTo(105);
        assertThat(orders("INSPECTING")).isEqualTo(15);
        assertThat(orders("PICKING")).isEqualTo(15);
        assertThat(orders("ALLOCATED")).isEqualTo(30);
        assertThat(orders("WAITING_STOCK")).isEqualTo(8);
        assertThat(orders("REQUESTED")).isEqualTo(25);
        assertThat(orders("CANCELLED")).isEqualTo(5);
        assertThat(count("select count(*) from picking_task_tb where status = 'PENDING'")).isEqualTo(30);
    }

    @Test
    void 반품_상태가_단계별로_나뉜다() {
        assertThat(returns("REQUESTED")).isEqualTo(40);
        assertThat(returns("INSPECTING")).isEqualTo(20);
        assertThat(returns("RESTOCKED")).isEqualTo(20);
        assertThat(returns("DISPOSED")).isEqualTo(10);
        assertThat(returns("QUARANTINED")).isEqualTo(10);
    }

    @Test
    void 재고_수량과_거래_이력이_맞는다() {
        assertThat(count("select sum(available_quantity) from inventory_balance_tb"))
                .isEqualTo(count("select sum(available_delta) from inventory_transaction_tb"));
        assertThat(count("select sum(allocated_quantity) from inventory_balance_tb"))
                .isEqualTo(count("select sum(allocated_delta) from inventory_transaction_tb"));
        // 우유 40개는 유통기한 빠른 LOT 30개와 다음 LOT 10개
        assertThat(jdbc.queryForList(
                "select quantity from allocation_tb order by id limit 2", Integer.class))
                .containsExactly(30, 10);
    }

    @Test
    void 적치_작업을_남기지_않는다() {
        assertThat(count("select count(*) from putaway_task_tb")).isEqualTo(112);
        assertThat(count("select count(*) from putaway_task_tb where status <> 'COMPLETED'")).isEqualTo(7);
        assertThat(count("select count(*) from inbound_order_tb where status = 'REQUESTED'")).isEqualTo(3);
        assertThat(count("select count(*) from inbound_order_tb where status = 'PUTAWAY_PENDING'")).isEqualTo(7);
    }

    @Test
    void 다시_실행해도_중복_생성하지_않는다() {
        initializer.run();

        assertThat(count("select count(*) from outbound_order_tb")).isEqualTo(203);
        assertThat(count("select count(*) from user_tb where login_id like 'demo-%'")).isEqualTo(2);
    }

    @Test
    void 오늘_출고_예정과_게시판_데이터를_만든다() {
        assertThat(jdbc.queryForObject("select count(*) from outbound_order_tb where cast(requested_date as date) = ?",
                Integer.class, TODAY))
                .isEqualTo(6);
        assertThat(count("select count(*) from board_post_tb where post_type = 'NOTICE'")).isEqualTo(10);
        assertThat(count("select count(*) from board_post_tb where post_type = 'HANDOVER'")).isEqualTo(50);
        assertThat(count("select count(*) from board_post_tb where status = 'DONE'")).isEqualTo(17);
        assertThat(count("select count(*) from board_comment_tb")).isEqualTo(25);
    }

    @Test
    void 부가_기능_데이터를_만든다() {
        assertThat(count("select count(*) from product_category")).isEqualTo(5);
        assertThat(count("select count(*) from picking_wave_tb")).isEqualTo(3);
        assertThat(count("select count(*) from lot_recall_tb")).isEqualTo(2);
        assertThat(count("select count(*) from return_to_supplier_tb")).isEqualTo(2);
        assertThat(count("select count(*) from inventory_disposal_request_tb")).isEqualTo(4);
        assertThat(count("select count(*) from stocktake_tb")).isEqualTo(3);
        assertThat(count("select count(*) from inventory_adjustment_tb")).isEqualTo(1);
        assertThat(jdbc.queryForList("select cutoff_time from outbound_setting_tb", LocalTime.class))
                .containsExactly(LocalTime.of(15, 0));
    }

    private int orders(String status) {
        return count("select count(*) from outbound_order_tb where status = '" + status + "'");
    }

    private int returns(String status) {
        return count("select count(*) from return_order_tb where status = '" + status + "'");
    }

    private int count(String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }
}
