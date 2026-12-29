package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.supplier.Supplier;
import com.foodlogistics.returnquality.qualityHold.QualityHoldRepository;
import com.foodlogistics.returnquality.qualityHold.QualityHoldStatus;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 각 요청이 독립적으로 커밋되도록 테스트별 조직을 만들고 클래스 전용 H2를 사용한다.
@SpringBootTest(properties = "spring.datasource.generate-unique-name=true")
@AutoConfigureMockMvc
@DirtiesContext
class InboundQuarantineTest {
    private static final String BASE = "/api/inbound-orders";
    private static final String HOLDS = BASE + "/quality-holds";
    private static final String HISTORY = BASE + "/return-to-supplier";
    private static final String RETURN = BASE + "/{id}/return-to-supplier";

    @MockitoBean SubscriptionAccessService subscriptionAccess;
    @Autowired MockMvc mvc;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;
    @Autowired InboundOrderService inbound;
    @Autowired QualityHoldRepository holds;

    private JwtPrincipal inspector;
    private JwtPrincipal processor;
    private Long supplierId;
    private Long productId;

    @BeforeEach
    void setup() {
        tx.executeWithoutResult(t -> {
            var org = new Organization("입고 격리 " + UUID.randomUUID());
            em.persist(org);
            inspector = user(org, "검수자", "INBOUND_STAFF");
            processor = user(org, "반송자", "ORG_ADMIN");
            var supplier = Supplier.builder().organization(org).code("S" + org.getId()).name("거래처").build();
            em.persist(supplier);
            supplierId = supplier.getId();
            var product = Product.builder().organization(org).sku("P" + org.getId()).name("우유")
                    .status(InventoryStatus.ACTIVE).storageType(StorageType.CHILLED).build();
            em.persist(product);
            productId = product.getId();
        });
    }

    private JwtPrincipal user(Organization org, String name, String role) {
        var user = User.builder().organization(org).name(name).loginId(UUID.randomUUID().toString())
                .encodedPassword("unused").build();
        em.persist(user);
        return new JwtPrincipal(user.getId(), org.getId(), user.getLoginId(),
                List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    private RequestPostProcessor as(JwtPrincipal user) {
        return authentication(new UsernamePasswordAuthenticationToken(user, null, user.authorities()));
    }

    private InboundOrderRes.InboundRes requestOrder() {
        return inbound.createOrder(inspector, new InboundOrderReq.OrderReq(supplierId, LocalDate.now(),
                List.of(new InboundOrderReq.LineReq(100, productId))));
    }

    private Long inspect(int pass, int temperature) {
        var today = LocalDate.now();
        var order = requestOrder();
        var lot = new InboundOrderReq.LotInspectionReq(100, today.minusDays(1).atStartOfDay(),
                today.plusDays(10).atStartOfDay(), pass > 0 && pass < 100 ? "파손" : null,
                BigDecimal.valueOf(temperature), pass, 100 - pass);
        var line = new InboundOrderReq.InspectionReq(order.lines().getFirst().inboundLineId(), List.of(lot));
        inbound.startInspection(inspector, order.inboundOrderId());
        inbound.inspection(inspector, new InboundOrderReq.OrderInspectionReq(List.of(line)), order.inboundOrderId());
        return order.inboundOrderId();
    }

    private Long holdId(Long orderId) {
        return em.createQuery("select h.id from QualityHold h where h.inboundOrder.id = :id", Long.class)
                .setParameter("id", orderId).getSingleResult();
    }

    private MockHttpServletRequestBuilder send(Long orderId, Long holdId, int quantity, int remaining) {
        return post(RETURN, orderId).contentType(MediaType.APPLICATION_JSON).content("""
                {"qualityHoldId":%d,"returnQuantity":%d,"reason":"납품처 회수","remainingQuantity":%d}
                """.formatted(holdId, quantity, remaining));
    }

    private void expectDeleteConflict(String reason) throws Exception {
        mvc.perform(delete("/api/products/{id}", productId).with(as(processor)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"))
                .andExpect(jsonPath("$.message").value(reason));
        var currentStatus = tx.execute(t -> em.find(Product.class, productId).getStatus());
        assertThat(currentStatus).isEqualTo(InventoryStatus.ACTIVE);
    }

    @Test
    void 입고_등록과_상품_삭제가_경합하면_한쪽만_성공한다() throws Exception {
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var createOrder = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(post(BASE).with(as(inspector)).contentType(MediaType.APPLICATION_JSON).content("""
                        {"supplierId":%d,"expectedDate":"%s","inboundLines":[{"productId":%d,"expectedQuantity":10}]}
                        """.formatted(supplierId, LocalDate.now(), productId))).andReturn().getResponse().getStatus();
            });
            var deleteProduct = pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(delete("/api/products/{id}", productId).with(as(processor)))
                        .andReturn().getResponse().getStatus();
            });
            int created = createOrder.get(10, TimeUnit.SECONDS);
            int deleted = deleteProduct.get(10, TimeUnit.SECONDS);
            assertThat(List.of(created, deleted)).isIn(List.of(201, 409), List.of(409, 204));
            tx.executeWithoutResult(t -> {
                var status = em.find(Product.class, productId).getStatus();
                var count = em.createQuery("select count(l) from InboundLine l where l.product.id = :product", Long.class)
                        .setParameter("product", productId).getSingleResult();
                assertThat(status).isEqualTo(created == 201 ? InventoryStatus.ACTIVE : InventoryStatus.DELETED);
                assertThat(count).isEqualTo(created == 201 ? 1L : 0L);
            });
        }
    }

    @Test
    void 입고_요청을_취소하면_상품을_삭제할_수_있다() throws Exception {
        var orderId = requestOrder().inboundOrderId();
        expectDeleteConflict("입고가 진행 중인 상품은 삭제할 수 없습니다.");
        inbound.cancel(inspector, orderId);
        mvc.perform(delete("/api/products/{id}", productId).with(as(processor)))
                .andExpect(status().isNoContent());
    }

    @Test
    void 검수_도중에는_상품을_삭제할_수_없다() throws Exception {
        var order = requestOrder();
        inbound.startInspection(inspector, order.inboundOrderId());
        expectDeleteConflict("입고가 진행 중인 상품은 삭제할 수 없습니다.");
    }

    @ParameterizedTest
    @ValueSource(ints = {100, 70})
    void 합격과_부분합격_후_확정과_적치_대기까지_삭제를_막는다(int pass) throws Exception {
        var order = inspect(pass, 4);
        expectDeleteConflict("입고가 진행 중인 상품은 삭제할 수 없습니다.");
        inbound.confirm(inspector, order);
        expectDeleteConflict("입고가 진행 중인 상품은 삭제할 수 없습니다.");
    }

    @Test
    void 전량_불합격이면_마지막_격리_잔량을_반송한_뒤에만_상품을_삭제할_수_있다() throws Exception {
        var order = inspect(0, 15);
        var hold = holdId(order);
        expectDeleteConflict("격리 재고가 남아 있는 상품은 삭제할 수 없습니다.");
        mvc.perform(send(order, hold, 99, 100).with(as(processor))).andExpect(status().isOk());
        expectDeleteConflict("격리 재고가 남아 있는 상품은 삭제할 수 없습니다.");
        mvc.perform(send(order, hold, 1, 1).with(as(processor))).andExpect(status().isOk());
        mvc.perform(delete("/api/products/{id}", productId).with(as(processor)))
                .andExpect(status().isNoContent());
    }

    @Test
    void 부분반송_후_잔량을_전부_반송하면_격리목록에서_빠지고_이력은_유지된다() throws Exception {
        var order = inspect(70, 4);
        var hold = holdId(order);
        inspect(0, 15);
        mvc.perform(get(HOLDS).with(as(inspector)).param("size", "1").param("sort", "quantity,asc"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.content[0].qualityHoldId").value(hold))
                .andExpect(jsonPath("$.data.content[0].handledByStaffName").value("검수자"))
                .andExpect(jsonPath("$.data.content[0].reason").value("파손"));
        mvc.perform(send(order, hold, 10, 30).with(as(processor)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.remainingQuantity").value(20))
                .andExpect(jsonPath("$.data.processedByStaffId").value(processor.userId()));
        assertThat(holds.findById(hold).orElseThrow().getStatus()).isEqualTo(QualityHoldStatus.HELD);
        mvc.perform(send(order, hold, 20, 20).with(as(processor))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.remainingQuantity").value(0));
        assertThat(holds.findById(hold).orElseThrow().getStatus()).isEqualTo(QualityHoldStatus.RETURNED_TO_SUPPLIER);
        assertThat(em.createQuery("select a.changeSummary from AuditLog a where a.targetId = :id"
                + " and a.targetType = 'QualityHold' and a.action = 'RETURNED_TO_SUPPLIER' order by a.id", String.class)
                .setParameter("id", hold).getResultList()).hasSize(2).first().asString().startsWith("거래처 반송 수량 ");
        mvc.perform(get(HOLDS).with(as(inspector))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].reason").value("온도불량"));
        mvc.perform(get(HISTORY).with(as(inspector)).param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.content[0].orderId").value(order))
                .andExpect(jsonPath("$.data.content[0].qualityHoldId").value(hold))
                .andExpect(jsonPath("$.data.content[0].processorName").value("반송자"))
                .andExpect(jsonPath("$.data.content[0].reason").value("납품처 회수"))
                .andExpect(jsonPath("$.data.content[0].processedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.content[0].returnQuantity").value(20));
        mvc.perform(get(HISTORY).with(as(inspector)).param("size", "1").param("page", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content[0].returnQuantity").value(10));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 31})
    void 잘못된_반송수량은_잔량과_이력을_바꾸지_않는다(int quantity) throws Exception {
        var order = inspect(70, 4);
        var hold = holdId(order);
        mvc.perform(send(order, hold, quantity, 30).with(as(inspector)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertThat(holds.findById(hold).orElseThrow().getRemainingQuantity()).isEqualTo(30);
        mvc.perform(get(HISTORY).with(as(inspector))).andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void 합격주문에_다른_격리건을_지정하거나_반송권한이_없으면_거부한다() throws Exception {
        var order = inspect(0, 15);
        var hold = holdId(order);
        var passed = inspect(100, 4);
        mvc.perform(send(passed, hold, 1, 100).with(as(inspector))).andExpect(status().isNotFound());
        var outbound = tx.execute(t -> user(em.find(Organization.class, inspector.organizationId()),
                "출고자", "OUTBOUND_STAFF"));
        mvc.perform(send(order, hold, 1, 100).with(as(outbound))).andExpect(status().isForbidden());
        mvc.perform(send(order, hold, 1, 100).with(as(inspector)).content("""
                {"qualityHoldId":%d,"returnQuantity":1,"remainingQuantity":100,"reason":"  "}
                """.formatted(hold))).andExpect(status().isBadRequest());
        assertThat(holds.findById(hold).orElseThrow().getRemainingQuantity()).isEqualTo(100);
    }

    @Test
    void 다른_조직에는_격리와_반송이력을_숨기고_반송도_거부한다() throws Exception {
        var order = inspect(0, 15);
        var hold = holdId(order);
        mvc.perform(send(order, hold, 5, 100).with(as(inspector))).andExpect(status().isOk());
        var other = tx.execute(t -> {
            var org = new Organization("다른 조직");
            em.persist(org);
            return user(org, "다른 검수자", "INBOUND_STAFF");
        });
        for (var path : List.of(HOLDS, HISTORY)) {
            mvc.perform(get(path).with(as(other))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.totalElements").value(0))
                    .andExpect(jsonPath("$.data.content").isEmpty());
        }
        mvc.perform(send(order, hold, 5, 95).with(as(other))).andExpect(status().isNotFound());
        assertThat(holds.findById(hold).orElseThrow().getRemainingQuantity()).isEqualTo(95);
    }

    @Test
    void 동일한_잔량에서_동시에_부분반송하면_한번만_차감하고_이력도_하나만_남는다() throws Exception {
        var order = inspect(70, 4);
        var hold = holdId(order);
        var start = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var results = java.util.stream.IntStream.range(0, 2).mapToObj(i -> pool.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return mvc.perform(send(order, hold, 10, 30).with(as(processor))).andReturn()
                        .getResponse().getStatus();
            })).toList();
            assertThat(List.of(results.getFirst().get(10, TimeUnit.SECONDS), results.getLast().get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 409);
        }
        mvc.perform(send(order, hold, 10, 30).with(as(processor)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONFLICT"));
        assertThat(holds.findById(hold).orElseThrow().getRemainingQuantity()).isEqualTo(20);
        mvc.perform(get(HISTORY).with(as(inspector))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].returnQuantity").value(10));
    }
}
