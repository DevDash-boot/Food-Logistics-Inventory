package com.foodlogistics.demo;

import com.foodlogistics.outbound.allocation.AllocationService;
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
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("local")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:demodata",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        // local 프로필의 시작 문장은 MySQL 전용이라 H2에서는 바꾼다
        "spring.datasource.hikari.connection-init-sql=SELECT 1",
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
    @Autowired AllocationService allocationService;

    @Test
    void 입고_출고_반품_재고를_목표_건수만큼_만든다() {
        // 전체 건수에는 미구독 조직의 입고 3건과 출고 2건 포함
        assertThat(count("select count(*) from inbound_order_tb")).isEqualTo(925);
        assertThat(count("select count(*) from outbound_order_tb")).isEqualTo(918);
        assertThat(count("select count(*) from return_order_tb")).isEqualTo(40);
        assertThat(count("select count(*) from inventory_balance_tb")).isGreaterThanOrEqualTo(100);
    }

    @Test
    void 출고_상태가_단계별로_나뉜다() {
        assertThat(orders("SHIPPED")).isEqualTo(796);
        assertThat(orders("INSPECTING")).isEqualTo(15);
        assertThat(orders("PICKING")).isEqualTo(15);
        assertThat(orders("ALLOCATED")).isEqualTo(47);
        assertThat(orders("WAITING_STOCK")).isEqualTo(9);
        assertThat(orders("REQUESTED")).isEqualTo(31);
        assertThat(orders("CANCELLED")).isEqualTo(5);
        assertThat(count("select count(*) from picking_task_tb where status = 'PENDING'")).isEqualTo(47);
    }

    @Test
    void 재고_부족_요청은_가용_재고보다_많지만_지나치게_크지_않다() {
        assertThat(count("select max(requested_quantity) from outbound_line_tb")).isLessThanOrEqualTo(300);
        assertThat(count("select count(*) from outbound_order_tb o join outbound_line_tb l on l.outbound_order_id = o.id "
                + "where o.status = 'WAITING_STOCK' and l.requested_quantity <= (select sum(b.available_quantity) "
                + "from inventory_balance_tb b join inventory_lot_tb t on t.id = b.inventory_lot_id "
                + "where t.product_id = l.product_id)")).isZero();
    }

    @Test
    void 하루_넘게_기다리는_부분_할당을_만든다() {
        Long orgId = jdbc.queryForObject("select organization_id from user_tb where login_id = 'demo-admin'", Long.class);

        assertThat(allocationService.partialAllocations(orgId, 24 * 60)).singleElement()
                .satisfies(partial -> {
                    assertThat(partial.allocatedQuantity()).isEqualTo(20);
                    // 자동 해제 전
                    assertThat(partial.elapsedMinutes()).isBetween(24 * 60L, 48 * 60L - 1);
                });
    }

    @Test
    void 결제_시연용_계정의_조직은_구독이_없다() {
        Long orgId = jdbc.queryForObject("select organization_id from user_tb where login_id = 'demo-billing'", Long.class);

        assertThat(count("select count(*) from subscription_tb where organization_id = " + orgId)).isZero();
    }

    @Test
    void 결제_시연용_조직에도_조회할_재고와_출고가_있다() {
        Long orgId = jdbc.queryForObject("select organization_id from user_tb where login_id = 'demo-billing'", Long.class);

        assertThat(jdbc.queryForObject("select count(*) from product where organization_id = ?",
                Integer.class, orgId)).isEqualTo(3);
        assertThat(jdbc.queryForObject("select count(*) from outbound_order_tb where organization_id = ?",
                Integer.class, orgId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from billing_key_tb where organization_id = ?",
                Integer.class, orgId)).isZero();
    }

    @Test
    void 할당_시연용_요청은_수량이_작다() {
        assertThat(count("select count(*) from outbound_order_tb o join outbound_line_tb l on l.outbound_order_id = o.id "
                + "where o.status = 'REQUESTED' and l.requested_quantity > 20")).isZero();
    }

    @Test
    void 리콜_LOT는_처리_중인_출고를_막지_않는다() {
        assertThat(count("select count(*) from lot_recall_tb where active = true")).isEqualTo(3);
        assertThat(count("select count(*) from allocation_tb a join lot_recall_tb r on r.lot_id = a.inventory_lot_id "
                + "where r.active = true and a.status in ('ALLOCATED', 'PICKED')")).isZero();
    }

    @Test
    void 반품_상태가_단계별로_나뉜다() {
        assertThat(returns("REQUESTED")).isEqualTo(8);
        assertThat(returns("REJECTED")).isEqualTo(3);
        assertThat(count("select count(*) from inbound_order_tb where status = 'INSPECTING'")).isEqualTo(4);
        assertThat(count("select count(*) from putaway_task_tb where status = 'IN_PROGRESS'")).isEqualTo(3);
        assertThat(count("select count(*) from putaway_task_tb where status = 'ON_HOLD'")).isEqualTo(3);
        assertThat(count("select count(distinct b.id) from inventory_balance_tb b join inventory_lot_tb l on l.id = b.inventory_lot_id "
                + "where b.available_quantity > 0 and l.expiration_date between current_date and dateadd('DAY', 7, current_date)"))
                .isEqualTo(4);
        assertThat(returns("INSPECTING")).isEqualTo(6);
        assertThat(returns("RESTOCKED")).isEqualTo(12);
        assertThat(returns("DISPOSED")).isEqualTo(5);
        assertThat(returns("QUARANTINED")).isEqualTo(6);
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
        assertThat(count("select count(*) from putaway_task_tb")).isEqualTo(887);
        assertThat(count("select count(*) from putaway_task_tb where status <> 'COMPLETED'")).isEqualTo(22);
    }

    @Test
    void 진행_중인_입고가_단계마다_두_자리다() {
        assertThat(count("select count(*) from inbound_order_tb where status = 'REQUESTED'")).isEqualTo(18);
        assertThat(count("select count(*) from inbound_order_tb where status in ('PASSED', 'PARTIAL_PASSED')")).isEqualTo(12);
        assertThat(count("select count(*) from inbound_order_tb where status = 'PUTAWAY_PENDING'")).isEqualTo(22);
    }

    @Test
    void 긴급_대기는_한_자리이고_단계마다_있다() {
        assertThat(count("select count(*) from outbound_order_tb where priority = 'HIGH' "
                + "and status not in ('SHIPPED', 'CANCELLED')")).isEqualTo(8);
        assertThat(jdbc.queryForList("select distinct status from outbound_order_tb where priority = 'HIGH' "
                + "and status not in ('SHIPPED', 'CANCELLED')", String.class))
                .containsExactlyInAnyOrder("REQUESTED", "WAITING_STOCK", "ALLOCATED", "PICKING");
    }

    @Test
    void 다시_실행해도_중복_생성하지_않는다() {
        initializer.run();

        assertThat(count("select count(*) from outbound_order_tb")).isEqualTo(918);
        assertThat(count("select count(*) from user_tb where login_id like 'demo-%'")).isEqualTo(10);
    }

    @Test
    void 오늘_출고_예정과_게시판_데이터를_만든다() {
        assertThat(jdbc.queryForObject("select count(*) from outbound_order_tb where status <> 'SHIPPED' and cast(requested_date as date) = ?",
                Integer.class, TODAY))
                .isEqualTo(20);
        assertThat(count("select count(*) from board_post_tb where post_type = 'NOTICE'")).isEqualTo(10);
        assertThat(count("select count(*) from board_post_tb where post_type = 'HANDOVER'")).isEqualTo(50);
        assertThat(count("select count(*) from board_post_tb where status = 'DONE'")).isEqualTo(38);
        assertThat(count("select count(*) from board_comment_tb")).isEqualTo(40);
    }

    @Test
    void 부가_기능_데이터를_만든다() {
        assertThat(count("select count(*) from product_category")).isEqualTo(10);
        assertThat(count("select count(*) from picking_wave_tb")).isEqualTo(3);
        assertThat(count("select count(*) from lot_recall_tb")).isEqualTo(5);
        assertThat(count("select count(*) from return_to_supplier_tb")).isEqualTo(2);
        assertThat(count("select count(*) from inventory_disposal_request_tb")).isEqualTo(10);
        assertThat(count("select count(*) from stocktake_tb")).isEqualTo(8);
        assertThat(count("select count(*) from inventory_adjustment_tb")).isEqualTo(4);
        assertThat(count("select count(*) from inventory_movement_tb")).isEqualTo(24);
        assertThat(count("select count(*) from inventory_movement_tb where status = 'COMPLETED'")).isEqualTo(18);
        assertThat(count("select count(*) from payment_tb")).isEqualTo(5);
        assertThat(count("select count(*) from subscription_tb")).isEqualTo(1);
        assertThat(jdbc.queryForList("select cutoff_time from outbound_setting_tb", LocalTime.class))
                .containsExactly(LocalTime.of(15, 0));
    }

    @Test
    void 지난_날짜에도_입고와_출고_실적이_있다() {
        // 출고 14일, 입고 28일
        assertThat(days("select cast(shipped_at as date) from outbound_order_tb where status = 'SHIPPED'"))
                .containsExactlyElementsOf(lastDays(14));
        assertThat(days("select cast(completed_at as date) from picking_task_tb where status = 'COMPLETED'"))
                .containsAll(lastDays(14));
        assertThat(days("select cast(created_at as date) from inventory_transaction_tb where type = 'PUTAWAY'"))
                .containsExactlyElementsOf(lastDays(28));
        // 이력도 같은 날짜
        assertThat(days("select cast(created_at as date) from audit_log_tb where action = 'OUTBOUND_SHIPPED'"))
                .containsExactlyElementsOf(lastDays(14));
    }

    @Test
    void 입고보다_먼저_출고하거나_순서가_뒤바뀐_기록이_없다() {
        assertThat(count("select count(*) from outbound_order_tb o join allocation_tb a on a.outbound_order_id = o.id "
                + "join inventory_transaction_tb t on t.inventory_balance_id = a.inventory_balance_id "
                + "where t.type = 'PUTAWAY' and o.shipped_at is not null and t.created_at >= a.created_at")).isZero();
        assertThat(count("select count(*) from outbound_order_tb o join picking_task_tb p on p.outbound_order_id = o.id "
                + "join shipping_inspection_tb s on s.outbound_order_id = o.id where o.status = 'SHIPPED' "
                + "and not (p.started_at < p.completed_at and p.completed_at < s.inspected_at "
                + "and s.inspected_at < o.shipped_at)")).isZero();
        assertThat(count("select count(*) from inventory_lot_tb where expiration_date <= manufactured_date")).isZero();
    }

    // 중소 규모 물류센터 기준, 재고 8,000~15,000개와 하루 입고·출고 300~600개
    @Test
    void 하루_물량과_재고가_중소_규모_물류센터에_맞는다() {
        assertThat(count("select count(*) from product")).isBetween(300, 800);
        assertThat(count("select sum(available_quantity + allocated_quantity + quarantined_quantity) from inventory_balance_tb"))
                .isBetween(8_000, 15_000);
        assertThat(count("select count(*) from user_role_tb")).isEqualTo(10);
        for (LocalDate day : lastDays(14)) {
            assertThat(onDay("select count(*) from outbound_order_tb where cast(shipped_at as date) = ?", day))
                    .as("출고 건수 %s", day).isBetween(50, 120);
            assertThat(onDay("select sum(l.quantity) from picking_line_tb l join picking_task_tb p on p.id = l.picking_task_id "
                    + "join outbound_order_tb o on o.id = p.outbound_order_id where cast(o.shipped_at as date) = ?", day))
                    .as("출고 수량 %s", day).isBetween(300, 600);
            assertThat(onDay("select count(distinct inbound_order_id) from putaway_task_tb "
                    + "where status = 'COMPLETED' and cast(completed_at as date) = ?", day))
                    .as("입고 건수 %s", day).isBetween(30, 60);
            assertThat(onDay("select sum(available_delta) from inventory_transaction_tb "
                    + "where type = 'PUTAWAY' and cast(created_at as date) = ?", day))
                    .as("입고 수량 %s", day).isBetween(300, 600);
        }
    }

    @Test
    void 인수인계는_분류별_담당자가_쓰고_번호_없는_제목이다() {
        assertThat(count("select count(distinct writer_id) from board_post_tb where post_type = 'HANDOVER'")).isEqualTo(9);
        assertThat(jdbc.queryForList("select title from board_post_tb where post_type = 'HANDOVER'", String.class))
                .doesNotHaveDuplicates()
                .noneMatch(title -> title.matches(".* \\d+$"));
        assertThat(count("select max(id) from board_post_tb where post_type = 'HANDOVER'")).isEqualTo(50);
    }

    @Test
    void 오늘_출고량이_오늘_입고량과_비슷한_규모다() {
        int received = jdbc.queryForObject("select sum(available_delta) from inventory_transaction_tb "
                + "where type = 'PUTAWAY' and cast(created_at as date) = ?", Integer.class, TODAY);
        int shipped = jdbc.queryForObject("select sum(l.quantity) from picking_line_tb l "
                + "join picking_task_tb p on p.id = l.picking_task_id join outbound_order_tb o on o.id = p.outbound_order_id "
                + "where cast(o.shipped_at as date) = ?", Integer.class, TODAY);

        assertThat(received).isBetween(300, 700);
        int minShipped = TODAY.getDayOfWeek().getValue() >= 6 ? 100 : 150;
        assertThat(shipped).isBetween(minShipped, 700);
    }

    @Test
    void 임박_만료_격리_필터에_할당과_격리_수량이_있다() {
        String stock = "select coalesce(sum(b.%s), 0) from inventory_balance_tb b "
                + "join inventory_lot_tb l on l.id = b.inventory_lot_id where %s";
        String expiring = "l.expiration_date between current_date and dateadd('DAY', 7, current_date)";
        String expired = "l.expiration_date < current_date";

        assertThat(count(stock.formatted("allocated_quantity", expiring))).isPositive();
        assertThat(count(stock.formatted("quarantined_quantity", expiring))).isPositive();
        assertThat(count(stock.formatted("allocated_quantity", expired))).isPositive();
        assertThat(count(stock.formatted("quarantined_quantity", expired))).isPositive();
        assertThat(count(stock.formatted("allocated_quantity", "b.quarantined_quantity > 0"))).isPositive();
    }

    // 화면에서 0건이나 평평한 그래프로 보이지 않는 데이터
    @Test
    void 납기_지연과_검수_불합격과_날짜별_변화가_있다() {
        assertThat(jdbc.queryForObject("select count(*) from outbound_order_tb "
                + "where status not in ('SHIPPED', 'CANCELLED') and cast(requested_date as date) < ?",
                Integer.class, TODAY)).isEqualTo(3);
        assertThat(count("select count(*) from shipping_inspection_tb where result = 'FAILED'")).isGreaterThanOrEqualTo(5);
        assertThat(lastDays(14).stream().map(day -> onDay("select sum(available_delta) from inventory_transaction_tb "
                + "where type = 'PUTAWAY' and cast(created_at as date) = ?", day)).distinct().count())
                .isGreaterThanOrEqualTo(4);
        assertThat(jdbc.queryForObject("select count(*) from picking_task_tb "
                + "where status = 'IN_PROGRESS' and started_at < ?", Integer.class,
                TODAY.atTime(19, 0))).isEqualTo(2);
        // 처리 전 반품이 최신 번호
        assertThat(jdbc.queryForList("select status from return_order_tb order by id desc limit 8", String.class))
                .containsOnly("REQUESTED");
    }

    private List<LocalDate> days(String sql) {
        return jdbc.queryForList(sql, LocalDate.class).stream().distinct().sorted().toList();
    }

    private List<LocalDate> lastDays(int count) {
        return IntStream.range(0, count).mapToObj(i -> TODAY.minusDays(count - 1L - i)).toList();
    }

    private int onDay(String sql, LocalDate day) {
        return jdbc.queryForObject(sql, Integer.class, day);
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
