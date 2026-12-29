package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.supplier.Supplier;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class InboundOrderQueryTest {
    private static final String BASE = "/api/inbound-orders";
    private static final String FIRST = "$.data.lineDetailRes[0]";

    // 이 테스트는 도메인 API 동작을 검증한다.
    // 구독 접근 정책은 별도 테스트에서 확인하므로 여기서는 구독 서비스를 mock 처리한다.
    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    @Autowired EntityManager em;
    @Autowired MockMvc mvc;
    @Autowired InboundOrderService service;

    private Organization org;
    private JwtPrincipal staff;
    private Supplier supplier;
    private Product chilled;

    @BeforeEach
    void setup() {
        org = new Organization("입고 조회 테스트");
        em.persist(org);
        staff = user(org, "inbound-query");
        supplier = supplier("SUP-A");
        chilled = product("냉장상품", StorageType.CHILLED);
    }

    private JwtPrincipal user(Organization organization, String loginId) {
        User user = User.builder().organization(organization).loginId(loginId)
                .name("검수자").encodedPassword("unused").build();
        em.persist(user);
        return new JwtPrincipal(user.getId(), organization.getId(), loginId,
                List.of(new SimpleGrantedAuthority("ROLE_INBOUND_STAFF")));
    }

    private RequestPostProcessor as(JwtPrincipal principal) {
        return authentication(new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    private Supplier supplier(String code) {
        Supplier item = Supplier.builder().organization(org).code(code).name(code).build();
        em.persist(item);
        return item;
    }

    private Product product(String name, StorageType type) {
        Product item = Product.builder().organization(org).sku(name).name(name)
                .storageType(type).status(InventoryStatus.ACTIVE).build();
        em.persist(item);
        return item;
    }

    private InboundOrderRes.InboundRes order(Supplier source, Product... products) {
        var lines = Arrays.stream(products).map(p -> new InboundOrderReq.LineReq(100, p.getId())).toList();
        return service.createOrder(staff, new InboundOrderReq.OrderReq(source.getId(), LocalDate.now(), lines));
    }

    private InboundOrderReq.InspectionReq inspection(Long lineId, int pass, String temperature, String reason) {
        var today = LocalDate.now().atStartOfDay();
        var lot = new InboundOrderReq.LotInspectionReq(100, today.minusDays(1), today.plusDays(30),
                reason, new BigDecimal(temperature), pass, 100 - pass);
        return new InboundOrderReq.InspectionReq(lineId, List.of(lot));
    }

    @ParameterizedTest
    @CsvSource({"INACTIVE,활성화", "DELETED,삭제"})
    void 등록할_수_없는_상품의_코드와_원인을_안내한다(InventoryStatus state, String cause) throws Exception {
        var item = product("FOOD002", StorageType.FROZEN);
        item.changeStatus(state);
        mvc.perform(post(BASE).with(as(staff)).contentType(MediaType.APPLICATION_JSON).content("""
                        {"supplierId":%d,"expectedDate":"%s","inboundLines":[
                        {"productId":%d,"expectedQuantity":10},{"productId":%d,"expectedQuantity":5}]}
                        """.formatted(supplier.getId(), LocalDate.now().plusDays(1), chilled.getId(), item.getId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"))
                .andExpect(jsonPath("$.message").value(containsString("FOOD002")))
                .andExpect(jsonPath("$.message").value(containsString(cause)));
    }

    private String passingInspectionBody(Long lineId) {
        var today = LocalDate.now().atStartOfDay();
        return """
                {"inspectionLines":[{"inboundLineId":%d,"lots":[{"receivedQuantity":100,"passQuantity":100,
                "failQuantity":0,"temperature":5,"manufactureDate":"%s","expirationDate":"%s"}]}]}
                """.formatted(lineId, today.minusDays(1), today.plusDays(30));
    }

    @ParameterizedTest
    @CsvSource({"REQUESTED,/inspection/start", "INSPECTING,/inspection"})
    void 기존_입고에_삭제된_상품이_있으면_검수_시작과_결과_저장을_거부한다(InboundStatus before, String path) throws Exception {
        var order = order(supplier, chilled);
        Long id = order.inboundOrderId();
        if (before == InboundStatus.INSPECTING) {
            service.startInspection(staff, id);
        }
        // 삭제 차단을 도입하기 전에 이미 상품이 삭제된 입고 건을 재현한다.
        chilled.changeStatus(InventoryStatus.DELETED);
        em.flush();
        em.clear();

        var request = post(BASE + "/{id}" + path, id).with(as(staff));
        if (before == InboundStatus.INSPECTING) {
            request.contentType(MediaType.APPLICATION_JSON)
                    .content(passingInspectionBody(order.lines().getFirst().inboundLineId()));
        }
        mvc.perform(request)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"))
                .andExpect(jsonPath("$.message").value(containsString(chilled.getSku())));
        mvc.perform(get(BASE + "/{id}", id).with(as(staff)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value(before.name()))
                .andExpect(jsonPath(FIRST + ".receivedQuantity").value(nullValue()))
                .andExpect(jsonPath(FIRST + ".inspectionId").value(nullValue()))
                .andExpect(jsonPath(FIRST + ".lotId").value(nullValue()));
    }

    @ParameterizedTest
    @CsvSource({"REQUESTED,검수를 먼저", "FAILED,전량 불합격", "PUTAWAY_PENDING,이미 입고 확정"})
    void 확정할_수_없는_이유를_상태별로_안내한다(InboundStatus state, String cause) throws Exception {
        var order = order(supplier, chilled);
        Long id = order.inboundOrderId();
        if (state != InboundStatus.REQUESTED) {
            int pass = state == InboundStatus.FAILED ? 0 : 100;
            var line = inspection(order.lines().getFirst().inboundLineId(), pass, "5", "파손");
            service.startInspection(staff, id);
            service.inspection(staff, new InboundOrderReq.OrderInspectionReq(List.of(line)), id);
            if (state == InboundStatus.PUTAWAY_PENDING) {
                service.confirm(staff, id);
            }
        }
        mvc.perform(post(BASE + "/{id}/confirm", id).with(as(staff)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"))
                .andExpect(jsonPath("$.message").value(containsString(cause)));
    }

    @Test
    void 중복_검수는_검수_완료를_안내한다() throws Exception {
        var order = order(supplier, chilled);
        var id = order.lines().getFirst().inboundLineId();
        var line = inspection(id, 100, "5", null);
        service.startInspection(staff, order.inboundOrderId());
        service.inspection(staff, new InboundOrderReq.OrderInspectionReq(List.of(line)), order.inboundOrderId());
        mvc.perform(post(BASE + "/{id}/inspection", order.inboundOrderId()).with(as(staff))
                        .contentType(MediaType.APPLICATION_JSON).content(passingInspectionBody(id)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"))
                .andExpect(jsonPath("$.message").value(containsString("이미 검수가 완료")));
    }

    @Test
    void 목록은_주문별로_항목을_집계하고_페이지와_정렬을_적용한다() throws Exception {
        var first = order(supplier, chilled);
        var second = order(supplier, chilled, product("냉동상품", StorageType.FROZEN));

        mvc.perform(get(BASE).with(as(staff)).param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(1))
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].inboundOrderId").value(second.inboundOrderId()))
                .andExpect(jsonPath("$.data.content[0].lineCount").value(2))
                .andExpect(jsonPath("$.data.content[0].createdAt").isString());

        mvc.perform(get(BASE).with(as(staff)).param("page", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].inboundOrderId").value(first.inboundOrderId()));
        mvc.perform(get(BASE).with(as(staff)).param("sort", "id,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].inboundOrderId").value(first.inboundOrderId()));
    }

    @Test
    void 거래처와_상태를_함께_검색하면_목록과_전체_건수에_동일하게_적용한다() throws Exception {
        var requested = order(supplier, chilled);
        order(supplier("SUP-B"), chilled);
        var inspected = order(supplier, chilled);
        var line = inspection(inspected.lines().getFirst().inboundLineId(), 100, "5", null);
        service.startInspection(staff, inspected.inboundOrderId());
        service.inspection(staff, new InboundOrderReq.OrderInspectionReq(List.of(line)), inspected.inboundOrderId());

        mvc.perform(get(BASE).with(as(staff)).param("supplierId", supplier.getId().toString())
                        .param("status", "REQUESTED").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].inboundOrderId").value(requested.inboundOrderId()));
    }

    @ParameterizedTest
    @CsvSource({"page,-1", "size,101", "sort,supplierName"})
    void 잘못된_페이징과_정렬은_거부한다(String key, String value) throws Exception {
        mvc.perform(get(BASE).with(as(staff)).param(key, value))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 다른_조직의_입고는_목록에서_제외하고_상세는_404를_반환한다() throws Exception {
        var order = order(supplier, chilled);
        Organization other = new Organization("다른 조직");
        em.persist(other);
        var otherStaff = user(other, "inbound-other");

        mvc.perform(get(BASE).with(as(otherStaff)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").isEmpty())
                .andExpect(jsonPath("$.data.totalElements").value(0));
        mvc.perform(get(BASE + "/{id}", order.inboundOrderId()).with(as(otherStaff)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void 검수_전에도_상세에_상품이_보이고_검수와_LOT는_비어있다() throws Exception {
        var order = order(supplier, chilled);
        mvc.perform(get(BASE + "/{id}", order.inboundOrderId()).with(as(staff)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.supplierId").value(supplier.getId()))
                .andExpect(jsonPath("$.data.status").value("REQUESTED"))
                .andExpect(jsonPath(FIRST + ".productId").value(chilled.getId()))
                .andExpect(jsonPath(FIRST + ".expectedQuantity").value(100))
                .andExpect(jsonPath(FIRST + ".receivedQuantity").value(nullValue()))
                .andExpect(jsonPath(FIRST + ".inspectionId").value(nullValue()))
                .andExpect(jsonPath(FIRST + ".lotId").value(nullValue()));
    }

    @Test
    void 검수시_불합격까지_LOT에_연결하고_합격분만_확정한다() throws Exception {
        var order = order(supplier, chilled, product("냉동상품", StorageType.FROZEN));
        Long id = order.inboundOrderId();
        var lines = order.lines();
        service.startInspection(staff, id);
        service.inspection(staff, new InboundOrderReq.OrderInspectionReq(List.of(
                inspection(lines.get(0).inboundLineId(), 70, "10", "파손"),
                inspection(lines.get(1).inboundLineId(), 0, "-17.99", "냉장 설비 고장"))), id);

        mvc.perform(get(BASE + "/{id}", id).with(as(staff)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PARTIAL_PASSED"))
                .andExpect(jsonPath(FIRST + ".result").value("PARTIAL_PASS"))
                .andExpect(jsonPath(FIRST + ".inspectorId").value(staff.userId()))
                .andExpect(jsonPath(FIRST + ".lotReceivedQuantity").value(100))
                .andExpect(jsonPath(FIRST + ".lotId").isNumber())
                .andExpect(jsonPath("$.data.lineDetailRes[1].lotId").isNumber());

        mvc.perform(post(BASE + "/{id}/confirm", id).with(as(staff)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lots.length()").value(1))
                .andExpect(jsonPath("$.data.lots[0].confirmQuantity").value(70));
        em.flush();
        em.clear();
        mvc.perform(get(BASE + "/{id}", id).with(as(staff)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PUTAWAY_PENDING"))
                .andExpect(jsonPath("$.data.lineDetailRes.length()").value(2))
                .andExpect(jsonPath(FIRST + ".passQuantity").value(70))
                .andExpect(jsonPath(FIRST + ".failQuantity").value(30))
                .andExpect(jsonPath(FIRST + ".reason").value("파손"))
                .andExpect(jsonPath(FIRST + ".lotId").isNumber())
                .andExpect(jsonPath(FIRST + ".lotNumber").isNotEmpty())
                .andExpect(jsonPath("$.data.lineDetailRes[1].result").value("FAILED"))
                .andExpect(jsonPath("$.data.lineDetailRes[1].reason").value("냉장 설비 고장"))
                .andExpect(jsonPath("$.data.lineDetailRes[1].lotId").isNumber());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    void 허용_온도_밖에서_전량불합격이면_빈_사유를_온도불량으로_저장한다(String reason) throws Exception {
        var order = order(supplier, chilled);
        var line = inspection(order.lines().getFirst().inboundLineId(), 0, "10.01", reason);
        service.startInspection(staff, order.inboundOrderId());
        service.inspection(staff, new InboundOrderReq.OrderInspectionReq(List.of(line)), order.inboundOrderId());
        em.flush();
        em.clear();
        mvc.perform(get(BASE + "/{id}", order.inboundOrderId()).with(as(staff)))
                .andExpect(status().isOk())
                .andExpect(jsonPath(FIRST + ".reason").value("온도불량"))
                .andExpect(jsonPath(FIRST + ".failQuantity").value(100));
    }

    @Test
    void 정상온도_전량합격은_불합격_사유를_남기지_않는다() throws Exception {
        var order = order(supplier, chilled);
        var line = inspection(order.lines().getFirst().inboundLineId(), 100, "0", "잘못 입력한 사유");
        service.startInspection(staff, order.inboundOrderId());
        service.inspection(staff, new InboundOrderReq.OrderInspectionReq(List.of(line)), order.inboundOrderId());
        mvc.perform(get(BASE + "/{id}", order.inboundOrderId()).with(as(staff)))
                .andExpect(status().isOk())
                .andExpect(jsonPath(FIRST + ".result").value("PASSED"))
                .andExpect(jsonPath(FIRST + ".reason").value(nullValue()));
    }

    @ParameterizedTest
    @CsvSource({"5,0,1,''", "10.01,1,1,파손", "5,100,-1,''"})
    void 사유누락_온도이탈_부분합격_기한경과는_검수를_거부한다(
            String temperature, int pass, int expiryDays, String reason) throws Exception {
        var order = order(supplier, chilled);
        var today = LocalDate.now().atStartOfDay();
        service.startInspection(staff, order.inboundOrderId());
        mvc.perform(post(BASE + "/{id}/inspection", order.inboundOrderId()).with(as(staff))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"inspectionLines":[{"inboundLineId":%d,"lots":[{"receivedQuantity":100,"passQuantity":%d,
                        "failQuantity":%d,"temperature":%s,"reason":"%s","manufactureDate":"%s","expirationDate":"%s"}]}]}
                        """.formatted(order.lines().getFirst().inboundLineId(), pass, 100 - pass,
                                temperature, reason, today.minusDays(2), today.plusDays(expiryDays))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
}
