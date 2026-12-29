package com.foodlogistics.inbound.putaway;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inbound.inbound_order.InboundOrderReq;
import com.foodlogistics.inbound.inbound_order.InboundOrderService;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.supplier.Supplier;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 요청별로 커밋하고, 다른 트랜잭션에서 재고와 이력을 확인한다.
@SpringBootTest(properties = "spring.datasource.generate-unique-name=true")
@AutoConfigureMockMvc
@DirtiesContext
class InboundPutawayTest {
    private static final String BASE = "/api/putaway-tasks";
    @Autowired MockMvc mvc;
    @Autowired InboundOrderService inbound;
    @Autowired EntityManager em;
    @Autowired JdbcTemplate db;
    @Autowired TransactionTemplate tx;
    @MockitoBean SubscriptionAccessService subscription;

    private JwtPrincipal inspector, worker;
    private Long supplierId, productId, cold, second, frozen, small;

    @BeforeEach
    void setup() {
        tx.executeWithoutResult(t -> {
            var org = new Organization("적치 " + UUID.randomUUID());
            em.persist(org);
            inspector = user(org, "입고자", "INBOUND_STAFF");
            worker = user(org, "재고담당", "INVENTORY_STAFF");
            var supplier = Supplier.builder().organization(org).code("S" + org.getId()).name("거래처").build();
            em.persist(supplier);
            supplierId = supplier.getId();
            var product = Product.builder().organization(org).sku("P" + org.getId()).name("우유")
                    .status(InventoryStatus.ACTIVE).storageType(StorageType.CHILLED).build();
            em.persist(product);
            productId = product.getId();
            var warehouse = Warehouse.builder().organization(org).code("W").name("창고").build();
            em.persist(warehouse);
            cold = location(warehouse, "C1", StorageType.CHILLED, 100);
            second = location(warehouse, "C2", StorageType.CHILLED, 100);
            frozen = location(warehouse, "F", StorageType.FROZEN, 100);
            small = location(warehouse, "C3", StorageType.CHILLED, 5);
        });
    }

    private Long location(Warehouse warehouse, String code, StorageType type, int capacity) {
        var location = StorageLocation.builder().warehouse(warehouse).code(code).storageType(type)
                .capacity(capacity).build();
        em.persist(location);
        return location.getId();
    }

    private JwtPrincipal user(Organization org, String name, String role) {
        var user = User.builder().organization(org).loginId(UUID.randomUUID().toString())
                .encodedPassword("unused").name(name).build();
        em.persist(user);
        return new JwtPrincipal(user.getId(), org.getId(), user.getLoginId(),
                List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    private RequestPostProcessor as(JwtPrincipal user) {
        return authentication(new UsernamePasswordAuthenticationToken(user, null, user.authorities()));
    }

    // LOT당 실입고 50개. 각 LOT의 합격 수량을 지정한다.
    private Long inspect(int... passed) {
        var today = LocalDate.now();
        var order = inbound.createOrder(inspector, new InboundOrderReq.OrderReq(supplierId, today,
                List.of(new InboundOrderReq.LineReq(50 * passed.length, productId))));
        var lots = IntStream.range(0, passed.length).mapToObj(i -> new InboundOrderReq.LotInspectionReq(
                50, today.minusDays(i + 1).atStartOfDay(), today.plusDays(10).atStartOfDay(),
                passed[i] < 50 ? "파손" : null, BigDecimal.valueOf(4), passed[i], 50 - passed[i])).toList();
        var line = new InboundOrderReq.InspectionReq(order.lines().getFirst().inboundLineId(), lots);
        inbound.startInspection(inspector, order.inboundOrderId());
        inbound.inspection(inspector, new InboundOrderReq.OrderInspectionReq(List.of(line)), order.inboundOrderId());
        return order.inboundOrderId();
    }

    private List<Long> tasks(Long order) {
        return db.queryForList("select id from putaway_task_tb where inbound_order_id = ? order by id", Long.class, order);
    }

    private Long startTask() throws Exception {
        Long order = inspect(50);
        inbound.confirm(inspector, order);
        Long task = tasks(order).getFirst();
        start(task);
        return task;
    }

    private void start(Long task) throws Exception {
        mvc.perform(post(BASE + "/{id}/start", task).with(as(inspector)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("성공"));
    }

    private MockHttpServletRequestBuilder complete(Long task, Long location, int quantity, int remaining) {
        return post(BASE + "/{id}/complete", task).with(as(worker)).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"storageLocationId":%d,"quantity":%d,"remainingQuantity":%d}
                        """.formatted(location, quantity, remaining));
    }

    private MockHttpServletRequestBuilder hold(Long task) {
        return post(BASE + "/{id}/hold", task).with(as(worker)).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"holdReason":"공간 확인"}
                        """);
    }

    private void assertStock(Long task, Long location, int expected) {
        assertThat(db.queryForObject("select used_capacity from storage_location where id = ?", Integer.class, location))
                .isEqualTo(expected);
        var balances = db.queryForList("""
                select b.available_quantity from inventory_balance_tb b
                join putaway_task_tb t on b.inventory_lot_id = t.inventory_lot_id
                where t.id = ? and b.storage_location_id = ?
                """, Integer.class, task, location);
        var deltas = db.queryForList("""
                select h.available_delta from inventory_transaction_tb h
                join putaway_line_tb l on h.reference_id = l.id
                join inventory_balance_tb b on b.id = h.inventory_balance_id
                where l.task_id = ? and l.location_id = ? and b.storage_location_id = l.location_id
                  and h.type = 'PUTAWAY' and h.reference_type = 'PUTAWAY_LINE'
                  and h.allocated_delta = 0 and h.quarantined_delta = 0
                  and h.created_by = l.processor_id and h.available_delta = l.quantity
                """, Integer.class, task, location);
        if (expected == 0) {
            assertThat(balances).isEmpty();
            assertThat(deltas).isEmpty();
        } else {
            assertThat(balances).containsExactly(expected);
            assertThat(deltas).containsExactly(expected);
        }
    }

    // 적치 작업 ID와 감사 행위별 저장 건수를 조회한다.
    private int auditCount(String action, Long taskId) {
        return db.queryForObject("""
            SELECT COUNT(*)
            FROM audit_log_tb
            WHERE action = ?
              AND target_type = 'PutawayTask'
              AND target_id = ?
            """, Integer.class, action, taskId);
    }

    @Test
    void 일부_품목이_미도착이면_도착분만_검수하고_적치하면_입고가_완료된다() throws Exception {
        Long missingId = tx.execute(t -> {
            var yogurt = Product.builder().organization(em.find(Organization.class, inspector.organizationId()))
                    .sku("Y" + inspector.organizationId()).name("요거트")
                    .status(InventoryStatus.ACTIVE).storageType(StorageType.CHILLED).build();
            em.persist(yogurt);
            return yogurt.getId();
        });
        var order = inbound.createOrder(inspector, new InboundOrderReq.OrderReq(supplierId, LocalDate.now(),
                List.of(new InboundOrderReq.LineReq(100, productId), new InboundOrderReq.LineReq(50, missingId))));
        Long id = order.inboundOrderId();
        Long milk = order.lines().getFirst().inboundLineId();
        Long yogurt = order.lines().getLast().inboundLineId();
        inbound.startInspection(inspector, id);

        var today = LocalDate.now();
        mvc.perform(post("/api/inbound-orders/{id}/inspection", id).with(as(inspector))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"inspectionLines":[
                          {"inboundLineId":%d,"lots":[],"missingReason":"  배송 누락  "},
                          {"inboundLineId":%d,"lots":[{"receivedQuantity":100,"passQuantity":100,
                            "failQuantity":0,"temperature":4,"manufactureDate":"%s","expirationDate":"%s"}]}
                        ]}
                        """.formatted(yogurt, milk, today.minusDays(1).atStartOfDay(), today.plusDays(10).atStartOfDay())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PASSED"))
                .andExpect(jsonPath("$.data.inspections.length()").value(1))
                .andExpect(jsonPath("$.data.inspections[0].inboundLineId").value(milk));

        inbound.confirm(inspector, id);
        assertThat(tasks(id)).hasSize(1);
        Long task = tasks(id).getFirst();
        start(task);
        mvc.perform(complete(task, cold, 100, 100)).andExpect(status().isOk());
        assertStock(task, cold, 100);
        assertThat(db.queryForList("select id from inventory_lot_tb where product_id = ?", Long.class, missingId))
                .isEmpty();
        mvc.perform(get("/api/inbound-orders/{id}", id).with(as(inspector)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.lineDetailRes.length()").value(2))
                .andExpect(jsonPath("$.data.lineDetailRes[0].receivedQuantity").value(100))
                .andExpect(jsonPath("$.data.lineDetailRes[0].missingReason").isEmpty())
                .andExpect(jsonPath("$.data.lineDetailRes[1].inboundLineId").value(yogurt))
                .andExpect(jsonPath("$.data.lineDetailRes[1].expectedQuantity").value(50))
                .andExpect(jsonPath("$.data.lineDetailRes[1].receivedQuantity").value(0))
                .andExpect(jsonPath("$.data.lineDetailRes[1].missingReason").value("배송 누락"))
                .andExpect(jsonPath("$.data.lineDetailRes[1].inspectionId").isEmpty())
                .andExpect(jsonPath("$.data.lineDetailRes[1].lotId").isEmpty());
    }

    @Test
    void 확정한_합격분만_생성하고_마지막_작업에서_주문이_완료된다() throws Exception {
        Long order = inspect(50, 0, 30);
        assertThat(tasks(order)).isEmpty();
        mvc.perform(post("/api/inbound-orders/{id}/confirm", order).with(as(inspector))).andExpect(status().isOk());
        mvc.perform(post("/api/inbound-orders/{id}/confirm", order).with(as(inspector))).andExpect(status().isConflict());
        assertThat(tasks(order)).hasSize(2);
        mvc.perform(get(BASE).with(as(worker)).param("orderId", order.toString()).param("status", "PENDING")
                        .param("productId", productId.toString()).param("size", "1").param("sort", "plannedQuantity,asc"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.content[0].plannedQuantity").value(30))
                .andExpect(jsonPath("$.data.content[0].completedQuantity").value(0))
                .andExpect(jsonPath("$.data.content[0].assigneeName").isEmpty());
        var ids = db.queryForList("select id from putaway_task_tb where inbound_order_id = ? order by planned_quantity",
                Long.class, order);
        start(ids.getFirst());
        mvc.perform(complete(ids.getFirst(), cold, 30, 30)).andExpect(status().isOk());
        mvc.perform(get("/api/inbound-orders/{id}", order).with(as(inspector)))
                .andExpect(jsonPath("$.data.status").value("PUTAWAY_PENDING"));
        start(ids.getLast());
        mvc.perform(complete(ids.getLast(), second, 50, 50)).andExpect(status().isOk());
        mvc.perform(get("/api/inbound-orders/{id}", order).with(as(inspector)))
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));
        assertStock(ids.getFirst(), cold, 30);
        assertStock(ids.getLast(), second, 50);
    }

    @Test
    void 두_위치에_나눠_적치하고_보류와_재개_후에도_처리_이력을_유지한다() throws Exception {
        Long task = startTask();
        assertStock(task, cold, 0);
        mvc.perform(complete(task, cold, 20, 50)).andExpect(status().isOk());
        mvc.perform(hold(task)).andExpect(status().isOk());
        mvc.perform(complete(task, second, 30, 30)).andExpect(status().isConflict());
        mvc.perform(get(BASE + "/{id}", task).with(as(inspector)))
                .andExpect(jsonPath("$.data.status").value("ON_HOLD"))
                .andExpect(jsonPath("$.data.holdReason").value("공간 확인"))
                .andExpect(jsonPath("$.data.heldStaffName").value("재고담당"))
                .andExpect(jsonPath("$.data.completedQuantity").value(20))
                .andExpect(jsonPath("$.data.remainingQuantity").value(30));
        start(task);
        mvc.perform(complete(task, second, 30, 30)).andExpect(status().isOk());
        mvc.perform(complete(task, second, 30, 30)).andExpect(status().isConflict());
        mvc.perform(get(BASE + "/{id}", task).with(as(worker)))
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.completedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.completedQuantity").value(50))
                .andExpect(jsonPath("$.data.assigneeName").value("입고자"))
                .andExpect(jsonPath("$.data.lines.length()").value(2))
                .andExpect(jsonPath("$.data.lines[0].storageLocationId").value(cold))
                .andExpect(jsonPath("$.data.lines[0].processorName").value("재고담당"))
                .andExpect(jsonPath("$.data.lines[0].remainingQuantity").value(30))
                .andExpect(jsonPath("$.data.lines[1].locationCode").value("C2"))
                .andExpect(jsonPath("$.data.lines[1].remainingQuantity").value(0));
        assertStock(task, cold, 20);
        assertStock(task, second, 30);
    }

    @Test
    void 잘못된_수량과_위치로_실패하면_작업과_상세와_재고가_함께_롤백된다() throws Exception {
        Long task = startTask();
        mvc.perform(complete(task, cold, 0, 50)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mvc.perform(complete(task, cold, 51, 50)).andExpect(status().isBadRequest());
        mvc.perform(complete(task, frozen, 50, 50)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(complete(task, small, 50, 50)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
        mvc.perform(get(BASE + "/{id}", task).with(as(worker)))
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.data.remainingQuantity").value(50))
                .andExpect(jsonPath("$.data.completedAt").isEmpty())
                .andExpect(jsonPath("$.data.lines").isEmpty());
        assertStock(task, frozen, 0);
        assertStock(task, small, 0);
        mvc.perform(complete(task, cold, 50, 50)).andExpect(status().isOk());
        assertStock(task, cold, 50);
    }

    @Test
    void 타_조직_데이터를_숨기고_역할과_구독으로_변경을_제한한다() throws Exception {
        Long task = startTask();
        var other = tx.execute(t -> {
            var org = new Organization("다른 센터");
            em.persist(org);
            return user(org, "관리자", "ORG_ADMIN");
        });
        var outbound = tx.execute(t -> user(em.find(Organization.class, inspector.organizationId()),
                "출고자", "OUTBOUND_STAFF"));
        mvc.perform(get(BASE).with(as(other))).andExpect(jsonPath("$.data.totalElements").value(0));
        mvc.perform(get(BASE + "/{id}", task).with(as(other))).andExpect(status().isNotFound());
        mvc.perform(post(BASE + "/{id}/start", task).with(as(other))).andExpect(status().isNotFound());
        mvc.perform(post(BASE + "/{id}/start", task).with(as(outbound))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        doThrow(new ApiException(ErrorCode.SUBSCRIPTION_REQUIRED)).when(subscription)
                .assertBusinessAccess(worker.organizationId());
        mvc.perform(complete(task, cold, 50, 50)).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_REQUIRED"));
        mvc.perform(get(BASE + "/{id}", task).with(as(worker))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.remainingQuantity").value(50));
        assertStock(task, cold, 0);
    }

    private List<Integer> race(MockHttpServletRequestBuilder first, MockHttpServletRequestBuilder second) throws Exception {
        var requests = List.of(first, second);
        var gate = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var results = requests.stream().map(request -> pool.submit(() -> {
                gate.await(5, TimeUnit.SECONDS);
                return mvc.perform(request).andReturn().getResponse().getStatus();
            })).toList();
            return List.of(results.getFirst().get(10, TimeUnit.SECONDS), results.getLast().get(10, TimeUnit.SECONDS));
        }
    }

    @Test
    void 같은_잔량으로_동시에_부분적치해도_한번만_반영한다() throws Exception {
        Long task = startTask();
        assertThat(race(complete(task, cold, 20, 50), complete(task, cold, 20, 50)))
                .containsExactlyInAnyOrder(200, 400);
        mvc.perform(complete(task, cold, 20, 50)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get(BASE + "/{id}", task).with(as(worker)))
                .andExpect(jsonPath("$.data.remainingQuantity").value(30))
                .andExpect(jsonPath("$.data.lines.length()").value(1));
        assertStock(task, cold, 20);
    }

    @Test
    void 전량_완료_두_요청_중_하나만_재고와_거래를_생성한다() throws Exception {
        Long task = startTask();
        assertThat(race(complete(task, cold, 50, 50), complete(task, cold, 50, 50)))
                .containsExactlyInAnyOrder(200, 409);
        assertStock(task, cold, 50);
    }

    @Test
    void 같은_주문의_서로_다른_작업을_동시에_완료해도_주문이_완료된다() throws Exception {
        Long order = inspect(50, 50);
        inbound.confirm(inspector, order);
        var ids = tasks(order);
        start(ids.getFirst());
        start(ids.getLast());
        assertThat(race(complete(ids.getFirst(), cold, 50, 50), complete(ids.getLast(), second, 50, 50)))
                .containsExactly(200, 200);
        mvc.perform(get("/api/inbound-orders/{id}", order).with(as(inspector)))
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));
        assertStock(ids.getFirst(), cold, 50);
        assertStock(ids.getLast(), second, 50);
    }

    @Test
    void 완료와_보류가_경합하면_성공한_요청과_상태_수량이_일치한다() throws Exception {
        Long task = startTask();
        var responses = race(complete(task, cold, 50, 50), hold(task));
        assertThat(responses).containsExactlyInAnyOrder(200, 409);
        boolean completed = responses.getFirst() == 200;
        mvc.perform(get(BASE + "/{id}", task).with(as(worker)))
                .andExpect(jsonPath("$.data.status").value(completed ? "COMPLETED" : "ON_HOLD"))
                .andExpect(jsonPath("$.data.remainingQuantity").value(completed ? 0 : 50))
                .andExpect(jsonPath("$.data.lines.length()").value(completed ? 1 : 0));
        assertStock(task, cold, completed ? 50 : 0);
    }

    @Test
    void 적치_시작_보류_재개와_부분적치마다_감사로그를_남긴다() throws Exception {
        Long task = startTask();

        mvc.perform(complete(task, cold, 20, 50))
                .andExpect(status().isOk());

        mvc.perform(hold(task))
                .andExpect(status().isOk());

        start(task);

        mvc.perform(complete(task, second, 30, 30))
                .andExpect(status().isOk());

        // 시작·재개 두 번, 보류 한 번, 적치 처리 두 번이 기록된다.
        assertThat(auditCount("PUTAWAY_STARTED", task)).isEqualTo(2);
        assertThat(auditCount("PUTAWAY_HELD", task)).isEqualTo(1);
        assertThat(auditCount("PUTAWAY_PROCESSED", task)).isEqualTo(2);
    }

    @Test
    void 긴_보류_사유는_원문을_저장하고_감사로그만_제한한다() throws Exception {
        Long task = startTask();
        String reason = "가".repeat(1000);

        // 최대 길이의 보류 사유도 정상 처리되는지 확인한다.
        mvc.perform(post(BASE + "/{id}/hold", task)
                        .with(as(worker))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {"holdReason":"%s"}
                            """.formatted(reason)))
                .andExpect(status().isOk());

        // 보류 사유 원문은 그대로 저장된다.
        String savedReason = db.queryForObject(
                "SELECT hold_reason FROM putaway_task_tb WHERE id = ?",
                String.class,
                task
        );
        assertThat(savedReason).isEqualTo(reason);

        // 감사 로그 요약은 255자로 제한된다.
        String summary = db.queryForObject("""
            SELECT change_summary
            FROM audit_log_tb
            WHERE action = 'PUTAWAY_HELD'
              AND target_type = 'PutawayTask'
              AND target_id = ?
            """, String.class, task);

        assertThat(summary).isEqualTo(("적치 보류 사유: " + reason).substring(0, 255));
    }
}
