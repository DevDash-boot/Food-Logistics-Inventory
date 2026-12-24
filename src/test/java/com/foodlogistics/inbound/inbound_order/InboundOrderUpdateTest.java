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
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class InboundOrderUpdateTest {
    private static final String ORDER = "/api/inbound-orders/{id}";

    @Autowired EntityManager em;
    @Autowired MockMvc mvc;
    @Autowired InboundOrderService service;

    private Organization org;
    private JwtPrincipal staff;
    private Supplier supplier;
    private Product original;

    // 이 테스트는 도메인 API 동작을 검증한다.
    // 구독 접근 정책은 별도 테스트에서 확인하므로 여기서는 구독 서비스를 mock 처리한다.
    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    @BeforeEach
    void setup() {
        org = new Organization("입고 수정 테스트");
        em.persist(org);
        staff = principal(org, "ROLE_INBOUND_STAFF");
        supplier = supplier("SUP-A");
        original = product("ITEM-A");
    }

    private JwtPrincipal principal(Organization organization, String role) {
        User user = User.builder()
                .organization(organization)
                .loginId("inbound-edit-" + java.util.UUID.randomUUID())
                .encodedPassword("test-password")
                .name("입고 수정 테스트 사용자")
                .build();
        em.persist(user);

        return new JwtPrincipal(
                user.getId(),
                organization.getId(),
                user.getLoginId(),
                List.of(new SimpleGrantedAuthority(role))
        );
    }

    private RequestPostProcessor as(JwtPrincipal user) {
        return authentication(new UsernamePasswordAuthenticationToken(user, null, user.authorities()));
    }

    private Supplier supplier(String code) {
        var item = Supplier.builder().organization(org).code(code).name(code).build();
        em.persist(item);
        return item;
    }

    private Product product(String sku) {
        var item = Product.builder().organization(org).sku(sku).name(sku)
                .storageType(StorageType.CHILLED).status(InventoryStatus.ACTIVE).build();
        em.persist(item);
        return item;
    }

    private InboundOrderRes.InboundRes order(Product... products) {
        var lines = Arrays.stream(products).map(p -> new InboundOrderReq.LineReq(100, p.getId())).toList();
        return service.createOrder(staff, new InboundOrderReq.OrderReq(supplier.getId(), LocalDate.now(), lines));
    }

    private ResultActions edit(Long id, String body) throws Exception {
        em.flush();
        em.clear();
        return mvc.perform(patch(ORDER, id).with(as(staff)).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private InboundOrderRes.InboundDetailRes reload(Long id) {
        em.flush();
        em.clear();
        return service.inboundDetailList(staff, id);
    }

    @Test
    void 상품_ID만_보내면_수량_누락으로_거부하고_기존_상품을_유지한다() throws Exception {
        var order = order(original);
        var id = order.inboundOrderId();
        var line = order.lines().getFirst().inboundLineId();
        var target = product("ITEM-B");

        edit(id, """
                {"updateLines":[{"inboundLineId":%d,"productId":%d}]}
                """.formatted(line, target.getId()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("updateLines[0].expectedQuantity"));
        var saved = reload(id).lineDetailRes().getFirst();
        assertThat(saved.inboundLineId()).isEqualTo(line);
        assertThat(saved.productId()).isEqualTo(original.getId());
        assertThat(saved.expectedQuantity()).isEqualTo(100);
        assertThat(saved.receivedQuantity()).isNull();
        assertThat(saved.lotId()).isNull();
    }

    @Test
    void 수량만_바꿀_때_상세_ID와_같은_번호의_상품이_없어도_된다() throws Exception {
        var order = order(original);
        if (order.lines().getFirst().inboundLineId().equals(original.getId())) {
            order = order(original);
        }
        edit(order.inboundOrderId(), """
                {"updateLines":[{"inboundLineId":%d,"expectedQuantity":1}]}
                """.formatted(order.lines().getFirst().inboundLineId())).andExpect(status().isOk());
        var saved = reload(order.inboundOrderId()).lineDetailRes().getFirst();
        assertThat(saved.inboundLineId()).isEqualTo(order.lines().getFirst().inboundLineId());
        assertThat(saved.productId()).isEqualTo(original.getId());
        assertThat(saved.expectedQuantity()).isOne();
    }

    @Test
    void 기존_거래처가_비활성이어도_같은_ID로_수량_수정이_가능하다() throws Exception {
        var order = order(original);
        supplier.changeStatus(InventoryStatus.INACTIVE);
        edit(order.inboundOrderId(), """
                {"supplierId":%d,"updateLines":[{"inboundLineId":%d,"expectedQuantity":42}]}
                """.formatted(supplier.getId(), order.lines().getFirst().inboundLineId()))
                .andExpect(status().isOk());
        var saved = reload(order.inboundOrderId());
        assertThat(saved.supplierId()).isEqualTo(supplier.getId());
        assertThat(saved.lineDetailRes().getFirst().expectedQuantity()).isEqualTo(42);
    }

    @Test
    void 다른_비활성_거래처로_변경하면_함께_요청한_수량도_변경하지_않는다() throws Exception {
        var order = order(original);
        var inactive = supplier("SUP-B");
        inactive.changeStatus(InventoryStatus.INACTIVE);
        edit(order.inboundOrderId(), """
                {"supplierId":%d,"updateLines":[{"inboundLineId":%d,"expectedQuantity":42}]}
                """.formatted(inactive.getId(), order.lines().getFirst().inboundLineId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
        var saved = reload(order.inboundOrderId());
        assertThat(saved.supplierId()).isEqualTo(supplier.getId());
        assertThat(saved.lineDetailRes().getFirst().expectedQuantity()).isEqualTo(100);
    }

    @Test
    void 한_품목에_새_품목을_추가한_뒤_기존_품목만_삭제한다() throws Exception {
        var order = order(original);
        var id = order.inboundOrderId();
        var added = product("ITEM-B");
        edit(id, """
                {"addLines":[{"productId":%d,"expectedQuantity":25}]}
                """.formatted(added.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lines.length()").value(2));
        assertThat(reload(id).lineDetailRes()).hasSize(2);

        edit(id, """
                {"deleteLineIds":[%d]}
                """.formatted(order.lines().getFirst().inboundLineId())).andExpect(status().isOk());
        assertThat(reload(id).lineDetailRes()).singleElement().satisfies(line -> {
            assertThat(line.productId()).isEqualTo(added.getId());
            assertThat(line.expectedQuantity()).isEqualTo(25);
        });
    }

    @Test
    void 거래처와_예정일_변경_중_마지막_품목을_새_품목으로_교체한다() throws Exception {
        var order = order(original);
        var next = supplier("SUP-B");
        var date = LocalDate.now().plusDays(3);
        var added = product("ITEM-B");
        edit(order.inboundOrderId(), """
                {"supplierId":%d,"expectedDate":"%s","deleteLineIds":[%d],
                 "addLines":[{"productId":%d,"expectedQuantity":25}]}
                """.formatted(next.getId(), date, order.lines().getFirst().inboundLineId(), added.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REQUESTED"));
        var saved = reload(order.inboundOrderId());
        assertThat(saved.supplierId()).isEqualTo(next.getId());
        assertThat(saved.expectedDate()).isEqualTo(date);
        assertThat(saved.lineDetailRes().getFirst().inboundLineId())
                .isNotEqualTo(order.lines().getFirst().inboundLineId());
        assertThat(saved.lineDetailRes()).extracting(InboundOrderRes.InboundLineDetailRes::productId)
                .containsExactly(added.getId());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void 다른_주문_항목이_포함되면_정상_항목도_삭제하지_않는다(boolean mixed) throws Exception {
        // 두 개를 삭제해도 한 개가 남아야 전체 삭제 검증과 구별할 수 있다.
        var order = order(original, product("ITEM-B"), product("ITEM-C"));
        var other = order(original);
        var foreign = other.lines().getFirst().inboundLineId();
        String ids = mixed ? order.lines().getFirst().inboundLineId() + "," + foreign : foreign.toString();
        edit(order.inboundOrderId(), """
                {"deleteLineIds":[%s]}
                """.formatted(ids))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertThat(reload(order.inboundOrderId()).lineDetailRes()).hasSize(3);
        assertThat(reload(other.inboundOrderId()).lineDetailRes()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"deleteLineIds\":[%1$d]}",
            "{\"updateLines\":[{\"inboundLineId\":%1$d}]}",
            "{\"updateLines\":[{\"inboundLineId\":%1$d,\"expectedQuantity\":null}]}",
            "{\"updateLines\":[{\"inboundLineId\":%1$d,\"expectedQuantity\":0}]}"
    })
    void 빈_수정과_잘못된_수량_및_삭제_요청을_거부한다(String body) throws Exception {
        var order = order(original);
        edit(order.inboundOrderId(), body.formatted(order.lines().getFirst().inboundLineId()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"deleteLineIds\":[%1$d,%1$d]}",
            "{\"updateLines\":[{\"inboundLineId\":%1$d,\"expectedQuantity\":10},{\"inboundLineId\":%1$d,\"expectedQuantity\":20}]}",
            "{\"updateLines\":[{\"inboundLineId\":%1$d,\"expectedQuantity\":10}],\"deleteLineIds\":[%1$d]}"
    })
    void 같은_항목에_중복되거나_상충하는_요청은_거부한다(String body) throws Exception {
        var order = order(original, product("ITEM-B"), product("ITEM-C"));
        edit(order.inboundOrderId(), body.formatted(order.lines().getFirst().inboundLineId()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 취소하면_상세항목을_보존하고_수정과_재취소를_막는다() throws Exception {
        var id = order(original).inboundOrderId();
        mvc.perform(post(ORDER + "/cancel", id).with(as(staff))).andExpect(status().isOk());
        var saved = reload(id);
        assertThat(saved.status()).isEqualTo(InboundStatus.CANCELLED);
        assertThat(saved.lineDetailRes()).hasSize(1);
        edit(id, "{\"supplierId\":%d}".formatted(supplier.getId()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATE"));
        mvc.perform(post(ORDER + "/cancel", id).with(as(staff)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("이미 취소된 입고요청입니다"));
    }

    @Test
    void 검수_시작_후에는_수정과_취소를_막는다() throws Exception {
        var id = order(original).inboundOrderId();
        em.find(InboundOrder.class, id).startInspection();
        edit(id, "{\"supplierId\":%d}".formatted(supplier.getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("검수가 이미 시작된 입고건은 수정 불가합니다"));
        mvc.perform(post(ORDER + "/cancel", id).with(as(staff)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("검수가 이미 시작된 입고건은 취소 불가합니다"));
    }

    @Test
    void 다른_조직의_입고_요청은_수정하거나_취소할_수_없다() throws Exception {
        var id = order(original).inboundOrderId();
        var other = new Organization("다른 조직");
        em.persist(other);
        var outsider = principal(other, "ROLE_INBOUND_STAFF");
        mvc.perform(patch(ORDER, id).with(as(outsider)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"supplierId\":%d}".formatted(supplier.getId())))
                .andExpect(status().isNotFound());
        mvc.perform(post(ORDER + "/cancel", id).with(as(outsider))).andExpect(status().isNotFound());
    }

    @Test
    void 출고_담당자는_수정과_취소_권한이_없다() throws Exception {
        var id = order(original).inboundOrderId();
        var outbound = principal(org, "ROLE_OUTBOUND_STAFF");
        mvc.perform(patch(ORDER, id).with(as(outbound)).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(post(ORDER + "/cancel", id).with(as(outbound))).andExpect(status().isForbidden());
    }
}
