package com.foodlogistics.inbound.inbound_order;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.supplier.Supplier;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import com.foodlogistics.inventory.domain.InventoryStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class InboundReceivingTest {
    private static final String BASE = "/api/inbound-orders";
    private static final LocalDateTime MADE = LocalDateTime.of(2026, 1, 2, 0, 0);

    // 이 테스트는 도메인 API 동작을 검증한다.
    // 구독 접근 정책은 별도 테스트에서 확인하므로 여기서는 구독 서비스를 mock 처리한다.
    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    @Autowired EntityManager em;
    @Autowired MockMvc mvc;
    @Autowired InboundOrderService service;
    @Autowired ReceivingInspectionRepository inspections;

    private JwtPrincipal principal;
    private Organization organization;
    private Supplier supplier;
    private Product product;

    @BeforeEach
    void setup() {
        organization = new Organization("입고 테스트");
        em.persist(organization);
        User user = User.builder().organization(organization).loginId("inbound-test")
                .name("검수자").encodedPassword("unused").build();
        em.persist(user);
        principal = new JwtPrincipal(user.getId(), organization.getId(), user.getLoginId(),
                List.of(new SimpleGrantedAuthority("ROLE_INBOUND_STAFF")));
        supplier = Supplier.builder().organization(organization).code("SUP").name("공급사").build();
        em.persist(supplier);
        product = product("냉장", StorageType.CHILLED);
    }

    private Product product(String sku, StorageType type) {
        Product item = Product.builder().organization(organization).sku(sku).name(sku)
                .storageType(type).status(InventoryStatus.ACTIVE).build();
        em.persist(item);
        return item;
    }

    private RequestPostProcessor staff() {
        return authentication(new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    private InboundOrderRes.InboundRes order(Product... items) {
        var lines = java.util.Arrays.stream(items)
                .map(item -> new InboundOrderReq.LineReq(100, item.getId())).toList();
        return service.createOrder(principal,
                new InboundOrderReq.OrderReq(supplier.getId(), LocalDate.now().plusDays(1), lines));
    }

    private InboundOrderReq.InspectionReq line(Long id, int pass, int fail, String temperature) {
        return new InboundOrderReq.InspectionReq(id, 100, MADE, MADE.plusYears(5),
                fail > 0 ? "온도 불량" : null, temperature == null ? null : new BigDecimal(temperature), pass, fail);
    }

    private Long replaceProduct(InboundOrderRes.InboundRes order, Product replacement) {
        var oldId = order.lines().getFirst().inboundLineId();
        var updated = service.update(principal, order.inboundOrderId(), new InboundOrderReq.UpdateOrderReq(
                null, null, List.of(new InboundOrderReq.LineReq(100, replacement.getId())), null, List.of(oldId)));
        var newId = updated.lines().getFirst().inboundLineId();
        assertThat(newId).isNotEqualTo(oldId);
        return newId;
    }

    @Test
    void 상품_교체_전_상세_ID로_보낸_검수는_거부한다() throws Exception {
        var order = order(product);
        replaceProduct(order, product("교체상품", StorageType.CHILLED));
        assertStaleInspectionRejected(order.inboundOrderId(), order.lines().getFirst().inboundLineId());
    }

    @Test
    void 신규_품목을_누락한_이전_화면의_검수는_거부한다() throws Exception {
        var order = order(product);
        var added = product("추가상품", StorageType.CHILLED);
        service.update(principal, order.inboundOrderId(), new InboundOrderReq.UpdateOrderReq(
                null, null, List.of(new InboundOrderReq.LineReq(100, added.getId())), null, null));
        assertStaleInspectionRejected(order.inboundOrderId(), order.lines().getFirst().inboundLineId());
    }

    private void assertStaleInspectionRejected(Long orderId, Long oldId) throws Exception {
        em.flush();
        em.clear();
        var today = LocalDate.now();
        mvc.perform(post(BASE + "/{id}/inspection", orderId).with(staff())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                {"inspectionLines":[{"inboundLineId":%d,"receivedQuantity":100,"passQuantity":100,
                "failQuantity":0,"temperature":4,"manufactureDate":"%s","expirationDate":"%s"}]}
                """.formatted(oldId, today.minusDays(1).atStartOfDay(), today.plusDays(10).atStartOfDay())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("입고 상세항목과 검수 항목이 일치하지 않습니다"));
    }

    @Test
    void 교체_후_신규_상세_ID로_검수하면_새_상품과_검수한_소비기한으로_LOT를_생성한다() {
        var order = order(product);
        var replacement = product("교체상품", StorageType.CHILLED);
        var newId = replaceProduct(order, replacement);
        em.flush();
        em.clear();
        var inspection = line(newId, 100, 0, "4");
        service.inspection(principal, new InboundOrderReq.OrderInspectionReq(List.of(inspection)), order.inboundOrderId());
        var confirmed = service.confirm(principal, order.inboundOrderId());
        assertThat(confirmed.lots()).singleElement().satisfies(lot -> {
            assertThat(lot.productId()).isEqualTo(replacement.getId());
            assertThat(lot.confirmQuantity()).isEqualTo(100);
            assertThat(lot.expirationDate()).isEqualTo(inspection.expirationDate().toLocalDate());
        });
    }

    @Test
    void 등록하면_주문과_상세_ID를_반환한다() throws Exception {
        mvc.perform(post(BASE).with(staff()).contentType(MediaType.APPLICATION_JSON).content("""
                {"supplierId":%d,"expectedDate":"%s","inboundLines":[{"productId":%d,"expectedQuantity":100}]}
                """.formatted(supplier.getId(), LocalDate.now().plusDays(1), product.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.inboundOrderId").isNumber())
                .andExpect(jsonPath("$.data.status").value("REQUESTED"))
                .andExpect(jsonPath("$.data.lines[0].inboundLineId").isNumber())
                .andExpect(jsonPath("$.data.lines[0].expectedQuantity").value(100));
    }

    @Test
    void 부분합격_검수_응답에_검수자_엔터티를_노출하지_않는다() throws Exception {
        var order = order(product);
        mvc.perform(post(BASE + "/{id}/inspection", order.inboundOrderId()).with(staff())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                {"inspectionLines":[{"inboundLineId":%d,"receivedQuantity":100,"passQuantity":70,
                "failQuantity":30,"reason":"파손","temperature":10,
                "manufactureDate":"2026-01-02T00:00:00","expirationDate":"2031-01-02T00:00:00"}]}
                """.formatted(order.lines().getFirst().inboundLineId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PARTIAL_PASSED"))
                .andExpect(jsonPath("$.data.inspections[0].result").value("PARTIAL_PASS"))
                .andExpect(jsonPath("$.data.inspections[0].inspectorId").value(principal.userId()))
                .andExpect(jsonPath("$.data.inspections[0].inspector").doesNotExist());
    }

    @Test
    void 부분합격_확정은_합격수량만_LOT에_연결하고_불합격수량은_보존한다() {
        var order = order(product, product("냉동", StorageType.FROZEN), product("불량", StorageType.CHILLED));
        Long id = order.inboundOrderId();
        var lines = order.lines();
        var result = service.inspection(principal, new InboundOrderReq.OrderInspectionReq(List.of(
                line(lines.get(0).inboundLineId(), 100, 0, "0"),
                line(lines.get(1).inboundLineId(), 70, 30, "-18"),
                line(lines.get(2).inboundLineId(), 0, 100, "15"))), id);
        assertThat(result.status()).isEqualTo(InboundStatus.PARTIAL_PASSED);
        var confirmed = service.confirm(principal, id);
        assertThat(confirmed.status()).isEqualTo(InboundStatus.PUTAWAY_PENDING);
        assertThat(confirmed.lots()).extracting(InboundOrderRes.ConfirmLotDetailRes::confirmQuantity)
                .containsExactlyInAnyOrder(100, 70);
        assertThat(confirmed.lots()).allSatisfy(lot -> {
            assertThat(lot.lotId()).isNotNull();
            assertThat(lot.manufactureDate()).isEqualTo(MADE.toLocalDate());
        });
        em.flush();
        var failed = inspections.findAllFailedInspections(id);
        assertThat(failed).extracting(ReceivingInspection::getFailQuantity).containsExactlyInAnyOrder(30, 100);
        assertThat(failed).filteredOn(i -> i.getPassQuantity() == 0)
                .allMatch(i -> i.getInventoryLot() == null);
        assertThat(em.createNativeQuery("""
                select sum(r.pass_quantity) from receiving_inspection_tb r
                join inventory_lot_tb t on t.id = r.inventory_lot_id
                join inbound_line_tb l on l.id = r.inbound_line_id where l.inbound_order_id = ?1
                """).setParameter(1, id).getSingleResult()).isEqualTo(170L);
        assertThatThrownBy(() -> service.confirm(principal, id)).isInstanceOf(ApiException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_STATE);
    }

    @ParameterizedTest
    @CsvSource({"100,0,10,PASSED", "0,100,15,FAILED"})
    void 전량합격은_확정하고_전량불합격은_거부한다(int pass, int fail, String temp, InboundStatus status) {
        var order = order(product);
        Long id = order.inboundOrderId();
        var req = new InboundOrderReq.OrderInspectionReq(List.of(
                line(order.lines().getFirst().inboundLineId(), pass, fail, temp)));
        assertThat(service.inspection(principal, req, id).status()).isEqualTo(status);
        if (status == InboundStatus.PASSED) {
            assertThat(service.confirm(principal, id).lots()).hasSize(1);
        } else {
            assertThatThrownBy(() -> service.confirm(principal, id))
                    .isInstanceOf(ApiException.class).extracting("errorCode").isEqualTo(ErrorCode.INVALID_STATE);
        }
    }

    @ParameterizedTest
    @CsvSource({"100,0,10.01", "100,0,-0.01", "100,0,", "70,20,5"})
    void 잘못된_온도나_수량은_거부한다(int pass, int fail, String temp) {
        var order = order(product);
        var req = new InboundOrderReq.OrderInspectionReq(List.of(
                line(order.lines().getFirst().inboundLineId(), pass, fail, temp)));
        assertThatThrownBy(() -> service.inspection(principal, req, order.inboundOrderId()))
                .isInstanceOf(ApiException.class).extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void 중복된_상세ID는_거부한다() {
        var order = order(product);
        var item = line(order.lines().getFirst().inboundLineId(), 100, 0, "5");
        var req = new InboundOrderReq.OrderInspectionReq(List.of(item, item));
        assertThatThrownBy(() -> service.inspection(principal, req, order.inboundOrderId()))
                .isInstanceOf(ApiException.class).extracting("errorCode").isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void 검수_전에는_확정할_수_없다() {
        var order = order(product);
        assertThatThrownBy(() -> service.confirm(principal, order.inboundOrderId()))
                .isInstanceOf(ApiException.class).extracting("errorCode").isEqualTo(ErrorCode.INVALID_STATE);
    }

    @Test
    void 다른_조직의_주문은_존재를_숨긴다() {
        var order = order(product);
        var other = new JwtPrincipal(principal.userId(), -1L, "other", principal.authorities());
        assertThatThrownBy(() -> service.confirm(other, order.inboundOrderId()))
                .isInstanceOf(ApiException.class).extracting("errorCode").isEqualTo(ErrorCode.NOT_FOUND);
    }

    @Test
    void 입고권한이_없는_사용자는_등록할_수_없다() throws Exception {
        var auth = new UsernamePasswordAuthenticationToken(principal, null,
                List.of(new SimpleGrantedAuthority("ROLE_OUTBOUND_STAFF")));
        mvc.perform(post(BASE).with(authentication(auth)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void 예정수량이_0이면_등록을_거부한다() throws Exception {
        mvc.perform(post(BASE).with(staff()).contentType(MediaType.APPLICATION_JSON).content("""
                {"supplierId":%d,"expectedDate":"%s","inboundLines":[{"productId":%d,"expectedQuantity":0}]}
                """.formatted(supplier.getId(), LocalDate.now().plusDays(1), product.getId())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
}
