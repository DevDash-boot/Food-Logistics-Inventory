package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 출고 요청 API의 상태 코드와 공통 응답·에러 형식이 API 명세와 맞는지 확인한다.
// 조직은 로그인 사용자(JwtPrincipal)에서 가져오므로 테스트마다 인증 정보를 넣고 호출한다.
@SpringBootTest
@org.springframework.context.annotation.Import(ShippableStockTestConfig.class)
@AutoConfigureMockMvc
@Transactional
class OutboundOrderControllerTest {

    private static final String BASE = "/api/outbound-orders";
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Seoul");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    // 이 테스트는 도메인 API 동작을 검증한다.
    // 구독 접근 정책은 별도 테스트에서 확인하므로 여기서는 구독 서비스를 mock 처리한다.
    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    @Autowired
    ProductRepository productRepository;
    private Long productId;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    OrganizationRepository organizationRepository;

    @Autowired
    CustomerRepository customerRepository;

    @Autowired
    UserRepository userRepository;

    private Long customerId;

    // 조직과 그 조직의 출고처를 만들고, 그 조직 사용자로 로그인한 상태에서 시작한다. 테스트 트랜잭션과 함께 롤백된다.
    @BeforeEach
    void setUpOrganizationAndCustomer() {
        Organization organization = saveOrganization("테스트 조직");
        productId = productRepository.save(Product.builder()
                .status(InventoryStatus.ACTIVE)
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build()).getId();
        customerId = customerRepository.save(Customer.create(organization, "C001", "테스트 출고처", null)).getId();
        TestSecurityContextHolder.setAuthentication(loginOf(organization));
    }

    private Organization saveOrganization(String name) {
        return organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, name));
    }

    // 출고 요청 등록·수정·취소는 감사 로그를 남기므로 조직에 속한 실제 사용자로 로그인한다.
    private Authentication loginOf(Organization organization) {
        User user = userRepository.save(User.builder()
                .loginId("outbound-tester-" + organization.getId())
                .encodedPassword("test-hash")
                .name("출고 테스트 사용자")
                .organization(organization)
                .build());
        JwtPrincipal principal = new JwtPrincipal(user.getId(), organization.getId(), user.getLoginId(),
                List.of(new SimpleGrantedAuthority("ROLE_OUTBOUND_STAFF")));
        return new UsernamePasswordAuthenticationToken(principal, null, principal.authorities());
    }

    // 오늘부터 7일 뒤 오전 9시 (요청일은 오늘 이후여야 하므로 고정 날짜를 쓰지 않는다)
    private static String futureRequestedDate() {
        return LocalDate.now(BUSINESS_ZONE).plusDays(7).atTime(9, 0).format(DATE_TIME);
    }

    private String createBody(int quantity) {
        return """
                {
                  "requestedDate": "%s",
                  "customerId": %d,
                  "lines": [ { "productId": %d, "requestedQuantity": %d } ]
                }
                """.formatted(futureRequestedDate(), customerId, productId, quantity);
    }

    // 등록하고 응답 본문을 돌려준다
    private String createOrder(int quantity) throws Exception {
        return mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(quantity)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    private long idOf(String body) {
        return ((Number) JsonPath.read(body, "$.data.id")).longValue();
    }

    private long lineIdOf(String body) {
        return ((Number) JsonPath.read(body, "$.data.lines[0].id")).longValue();
    }

    // ---------- 등록 ----------

    @Test
    void 등록하면_201과_공통_성공_형식으로_응답한다() throws Exception {
        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(20)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").isNumber())
                .andExpect(jsonPath("$.data.status").value("REQUESTED"))
                .andExpect(jsonPath("$.data.requestedDate").value(futureRequestedDate()))
                .andExpect(jsonPath("$.data.lines[0].productId").value(productId.intValue()))
                .andExpect(jsonPath("$.data.lines[0].requestedQuantity").value(20))
                // 가용 수량은 상세에서만 채우므로 등록 응답에는 없다
                .andExpect(jsonPath("$.data.lines[0].availableQuantity").doesNotExist())
                .andExpect(jsonPath("$.message").value("성공"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void 상품이_없으면_400_VALIDATION_FAILED() throws Exception {
        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "requestedDate": "2026-12-10T09:00:00", "customerId": %d, "lines": [] }
                                """.formatted(customerId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("lines")));
    }

    @Test
    void 요청_수량이_0이면_400_VALIDATION_FAILED와_목록_요소_필드명을_준다() throws Exception {
        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(0)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("lines[0].requestedQuantity")));
    }

    @Test
    void 같은_상품을_여러_줄로_보내면_400_VALIDATION_FAILED() throws Exception {
        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "requestedDate": "%s",
                                  "customerId": %d,
                                  "lines": [
                                    { "productId": %d, "requestedQuantity": 5 },
                                    { "productId": %d, "requestedQuantity": 3 }
                                  ]
                                }
                                """.formatted(futureRequestedDate(), customerId, productId, productId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 요청일이_어제이면_400_VALIDATION_FAILED() throws Exception {
        String yesterday = LocalDate.now(BUSINESS_ZONE).minusDays(1).atTime(9, 0).format(DATE_TIME);

        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "requestedDate": "%s",
                                  "customerId": %d,
                                  "lines": [ { "productId": %d, "requestedQuantity": 5 } ]
                                }
                                """.formatted(yesterday, customerId, productId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    // ---------- 조회 ----------

    @Test
    void 상세는_200과_라인별_가용_수량을_준다() throws Exception {
        long id = idOf(createOrder(20));

        mockMvc.perform(get(BASE + "/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.lines[0].availableQuantity").isNumber());
    }

    @Test
    void 없는_요청_상세는_404_NOT_FOUND() throws Exception {
        mockMvc.perform(get(BASE + "/{id}", 999_999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void 목록은_공통_페이징_형식으로_응답한다() throws Exception {
        createOrder(20);

        mockMvc.perform(get(BASE).param("status", "REQUESTED").param("page", "0").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").isArray())
                .andExpect(jsonPath("$.data.content[0].status").value("REQUESTED"))
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalElements").isNumber());
    }

    // ---------- 인증·조직 범위 ----------

    @Test
    void 로그인하지_않으면_401_UNAUTHORIZED() throws Exception {
        mockMvc.perform(get(BASE).with(anonymous()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void 다른_조직_사용자에게는_요청이_404_NOT_FOUND() throws Exception {
        long id = idOf(createOrder(20));
        Organization other = saveOrganization("다른 조직");

        mockMvc.perform(get(BASE + "/{id}", id).with(authentication(loginOf(other))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    // ---------- 수량 수정 ----------

    @Test
    void 수량_수정은_200과_수정된_요청을_준다() throws Exception {
        String created = createOrder(20);

        mockMvc.perform(patch(BASE + "/{id}/lines/{lineId}", idOf(created), lineIdOf(created))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "requestedQuantity": 30 }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lines[0].requestedQuantity").value(30));
    }

    @Test
    void 수정_수량이_0이면_400_VALIDATION_FAILED() throws Exception {
        String created = createOrder(20);

        mockMvc.perform(patch(BASE + "/{id}/lines/{lineId}", idOf(created), lineIdOf(created))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "requestedQuantity": 0 }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 요청일과_수량과_우선순위를_한_번에_바꾸면_200이고_상품_이름도_준다() throws Exception {
        String created = createOrder(20);

        mockMvc.perform(patch(BASE + "/{id}", idOf(created))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "requestedDate": "%s", "priority": "HIGH",
                                  "lines": [ { "lineId": %d, "requestedQuantity": 30 } ] }
                                """.formatted(futureRequestedDate(), lineIdOf(created))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.priority").value("HIGH"))
                .andExpect(jsonPath("$.data.lines[0].requestedQuantity").value(30))
                .andExpect(jsonPath("$.data.lines[0].productName").isNotEmpty());
    }

    @Test
    void 한_번에_바꿀_때_수량이_0이거나_라인이_없으면_400_VALIDATION_FAILED() throws Exception {
        String created = createOrder(20);

        for (String line : new String[]{
                "{ \"lineId\": %d, \"requestedQuantity\": 0 }".formatted(lineIdOf(created)),
                "{ \"requestedQuantity\": 5 }", "null"}) {
            mockMvc.perform(patch(BASE + "/{id}", idOf(created))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{ \"lines\": [" + line + "] }"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
    }

    // ---------- 취소 ----------

    @Test
    void 취소는_200이고_다시_취소하면_409_INVALID_STATE() throws Exception {
        long id = idOf(createOrder(20));

        mockMvc.perform(post(BASE + "/{id}/cancel", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));

        mockMvc.perform(post(BASE + "/{id}/cancel", id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    // ---------- 진행 이력 ----------

    @Test
    void 진행_이력은_등록과_취소를_시각순으로_준다() throws Exception {
        long id = idOf(createOrder(20));
        mockMvc.perform(post(BASE + "/{id}/cancel", id)).andExpect(status().isOk());

        mockMvc.perform(get(BASE + "/{id}/history", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].action").value("OUTBOUND_REQUESTED"))
                .andExpect(jsonPath("$.data[1].action").value("OUTBOUND_CANCELLED"))
                .andExpect(jsonPath("$.data[0].actorName").exists())
                .andExpect(jsonPath("$.data[0].createdAt").exists());
    }

    @Test
    void 다른_요청의_이력은_섞이지_않는다() throws Exception {
        long first = idOf(createOrder(20));
        long second = idOf(createOrder(10));
        mockMvc.perform(post(BASE + "/{id}/cancel", second)).andExpect(status().isOk());

        mockMvc.perform(get(BASE + "/{id}/history", first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].action").value("OUTBOUND_REQUESTED"));
    }

    @Test
    void 없는_요청의_이력은_404_NOT_FOUND() throws Exception {
        mockMvc.perform(get(BASE + "/{id}/history", Long.MAX_VALUE))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void 다른_조직_사용자는_이력을_볼_수_없다() throws Exception {
        long id = idOf(createOrder(20));
        Organization other = saveOrganization("다른 조직");

        mockMvc.perform(get(BASE + "/{id}/history", id).with(authentication(loginOf(other))))
                .andExpect(status().isNotFound());
    }

    // ---------- 재고 확인 ----------

    @Test
    void 재고_확인은_200과_라인별_가용_수량과_부족분을_준다() throws Exception {
        // 임시 재고 구현은 모든 상품을 100개로 본다. 요청 20개는 충분하다.
        long id = idOf(createOrder(20));

        mockMvc.perform(get(BASE + "/{id}/stock-check", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.allAvailable").value(true))
                .andExpect(jsonPath("$.data.lines[0].productId").value(productId.intValue()))
                .andExpect(jsonPath("$.data.lines[0].requestedQuantity").value(20))
                .andExpect(jsonPath("$.data.lines[0].availableQuantity").value(100))
                .andExpect(jsonPath("$.data.lines[0].shortage").value(0));
    }

    @Test
    void 가용_수량보다_많이_요청하면_부족분을_계산하고_allAvailable은_false다() throws Exception {
        // 요청 150개, 가용 100개 → 부족 50개
        long id = idOf(createOrder(150));

        mockMvc.perform(get(BASE + "/{id}/stock-check", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allAvailable").value(false))
                .andExpect(jsonPath("$.data.lines[0].availableQuantity").value(100))
                .andExpect(jsonPath("$.data.lines[0].shortage").value(50));
    }

    @Test
    void 재고_확인은_요청_상태를_바꾸지_않는다() throws Exception {
        long id = idOf(createOrder(150));

        mockMvc.perform(get(BASE + "/{id}/stock-check", id)).andExpect(status().isOk());

        mockMvc.perform(get(BASE + "/{id}", id))
                .andExpect(jsonPath("$.data.status").value("WAITING_STOCK"));
    }

    @Test
    void 취소된_요청도_재고_확인은_200으로_조회된다() throws Exception {
        long id = idOf(createOrder(20));
        mockMvc.perform(post(BASE + "/{id}/cancel", id)).andExpect(status().isOk());

        mockMvc.perform(get(BASE + "/{id}/stock-check", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id));
    }

    @Test
    void 없는_요청의_재고_확인은_404_NOT_FOUND() throws Exception {
        mockMvc.perform(get(BASE + "/{id}/stock-check", 999_999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void 요청일을_바꾸면_200과_바뀐_요청일이_나온다() throws Exception {
        String created = createOrder(20);
        String newDate = LocalDate.now(BUSINESS_ZONE).plusDays(10).atTime(9, 0).format(DATE_TIME);

        mockMvc.perform(patch(BASE + "/{id}", idOf(created))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedDate\": \"" + newDate + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(idOf(created)))
                .andExpect(jsonPath("$.data.requestedDate").value(newDate));
    }

    @Test
    void 변경할_값이_없으면_400_VALIDATION_FAILED() throws Exception {
        String created = createOrder(20);

        mockMvc.perform(patch(BASE + "/{id}", idOf(created))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 없는_요청의_변경은_404_NOT_FOUND() throws Exception {
        mockMvc.perform(patch(BASE + "/{id}", 999_999)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\": " + customerId + "}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void 복사하면_201과_새_요청이_나온다() throws Exception {
        String created = createOrder(20);

        mockMvc.perform(post(BASE + "/{id}/copy", idOf(created)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").isNumber())
                .andExpect(jsonPath("$.data.id").value(org.hamcrest.Matchers.not((int) idOf(created))))
                .andExpect(jsonPath("$.data.lines[0].requestedQuantity").value(20));
    }

    @Test
    void 요청일을_보내고_복사할_수_있다() throws Exception {
        String created = createOrder(20);
        String newDate = LocalDate.now(BUSINESS_ZONE).plusDays(12).atTime(9, 0).format(DATE_TIME);

        mockMvc.perform(post(BASE + "/{id}/copy", idOf(created))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedDate\": \"" + newDate + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.requestedDate").value(newDate));
    }

    @Test
    void 없는_요청의_복사는_404_NOT_FOUND() throws Exception {
        mockMvc.perform(post(BASE + "/{id}/copy", 999_999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void 사유를_보내고_취소하면_200과_사유가_나온다() throws Exception {
        String created = createOrder(20);

        mockMvc.perform(post(BASE + "/{id}/cancel", idOf(created))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"CUSTOMER_REQUEST\", \"memo\": \"출고처 요청\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelReason").value("CUSTOMER_REQUEST"))
                .andExpect(jsonPath("$.data.cancelMemo").value("출고처 요청"));
    }

    @Test
    void 본문_없이_취소해도_200이고_사유는_비어_있다() throws Exception {
        String created = createOrder(20);

        mockMvc.perform(post(BASE + "/{id}/cancel", idOf(created)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.cancelReason").doesNotExist());
    }

    @Test
    void 취소_본문에_사유가_없거나_없는_값이면_400() throws Exception {
        String created = createOrder(20);

        mockMvc.perform(post(BASE + "/{id}/cancel", idOf(created))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"memo\": \"사유 없음\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(post(BASE + "/{id}/cancel", idOf(created))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"BORED\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(BASE + "/{id}/cancel", idOf(created))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"OTHER\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 다른_담당_역할은_출고_변경이_403_FORBIDDEN() throws Exception {
        JwtPrincipal principal = new JwtPrincipal(2L, 1L, "inbound-tester",
                List.of(new SimpleGrantedAuthority("ROLE_INBOUND_STAFF")));
        Authentication inbound = new UsernamePasswordAuthenticationToken(principal, null, principal.authorities());

        mockMvc.perform(post(BASE).with(authentication(inbound))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(1)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(patch(BASE + "/{id}/lines/{lineId}", 1, 1).with(authentication(inbound))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedQuantity\": 1}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post(BASE + "/{id}/copy", 1).with(authentication(inbound)))
                .andExpect(status().isForbidden());

        mockMvc.perform(patch(BASE + "/{id}", 1).with(authentication(inbound))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\": 1}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void 조직_관리자는_출고_등록과_수정이_가능하다() throws Exception {
        JwtPrincipal current = (JwtPrincipal) TestSecurityContextHolder.getContext().getAuthentication().getPrincipal();
        JwtPrincipal principal = new JwtPrincipal(current.userId(), current.organizationId(), "admin-tester",
                List.of(new SimpleGrantedAuthority("ROLE_ORG_ADMIN")));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));

        String created = createOrder(20);

        mockMvc.perform(patch(BASE + "/{id}/lines/{lineId}", idOf(created), lineIdOf(created))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requestedQuantity\": 30}"))
                .andExpect(status().isOk());
    }
}
