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

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 출고 요청 API 명세(API-명세.md)에 적힌 오류 계약을 HTTP 수준에서 확인한다. (#14)
// 정상 흐름은 OutboundOrderControllerTest 가 확인하므로 여기서는 400·404·409·415 같은 실패·경계 응답만 다룬다.
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OutboundOrderApiContractTest {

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

    private Organization organization;
    private Long customerId;

    @BeforeEach
    void login() {
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "계약 테스트 조직"));
        productId = productRepository.save(Product.builder()
                .status(InventoryStatus.ACTIVE)
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build()).getId();
        customerId = customerRepository.save(Customer.create(organization, "C001", "테스트 출고처", null)).getId();
        TestSecurityContextHolder.setAuthentication(loginOf(organization));
    }

    // 출고 요청 등록·수정·취소는 감사 로그를 남기므로 조직에 속한 실제 사용자로 로그인한다.
    private Authentication loginOf(Organization organization) {
        User user = userRepository.save(User.builder()
                .loginId("contract-tester-" + organization.getId())
                .encodedPassword("test-hash")
                .name("출고 테스트 사용자")
                .organization(organization)
                .build());
        JwtPrincipal principal = new JwtPrincipal(user.getId(), organization.getId(), user.getLoginId(),
                List.of(new SimpleGrantedAuthority("ROLE_OUTBOUND_STAFF")));
        return new UsernamePasswordAuthenticationToken(principal, null, principal.authorities());
    }

    private static String futureRequestedDate() {
        return LocalDate.now(BUSINESS_ZONE).plusDays(7).atTime(9, 0).format(DATE_TIME);
    }

    private String body(String requestedDate, String customerField) {
        return """
                {
                  "requestedDate": %s,
                  %s
                  "lines": [ { "productId": %d, "requestedQuantity": 20 } ]
                }
                """.formatted(requestedDate, customerField, productId);
    }

    private String createOrder() throws Exception {
        return mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("\"" + futureRequestedDate() + "\"", "\"customerId\": " + customerId + ",")))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    private long idOf(String created) {
        return ((Number) JsonPath.read(created, "$.data.id")).longValue();
    }

    private long lineIdOf(String created) {
        return ((Number) JsonPath.read(created, "$.data.lines[0].id")).longValue();
    }

    // ---------- 등록 요청 검증 ----------

    @Test
    void 출고처가_없으면_400_VALIDATION_FAILED이고_필드는_customerId다() throws Exception {
        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("\"" + futureRequestedDate() + "\"", "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("customerId")));
    }

    @Test
    void 요청일에_날짜만_보내면_400이다() throws Exception {
        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("\"2099-12-10\"", "\"customerId\": " + customerId + ",")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 요청일이_없으면_400_VALIDATION_FAILED() throws Exception {
        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("null", "\"customerId\": " + customerId + ",")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 없는_출고처로_등록하면_404_NOT_FOUND() throws Exception {
        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("\"" + futureRequestedDate() + "\"", "\"customerId\": 999999,")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void 다른_조직의_출고처로_등록하면_404_NOT_FOUND() throws Exception {
        Organization other = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));
        Long otherCustomerId = customerRepository.save(Customer.create(other, "X001", "남의 출고처", null)).getId();

        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("\"" + futureRequestedDate() + "\"", "\"customerId\": " + otherCustomerId + ",")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void JSON이_깨지면_400_INVALID_REQUEST() throws Exception {
        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void JSON이_아닌_본문은_415_MEDIA_TYPE_NOT_SUPPORTED() throws Exception {
        mockMvc.perform(post(BASE)
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("hello"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("MEDIA_TYPE_NOT_SUPPORTED"));
    }

    // ---------- 경로·상태 오류 ----------

    @Test
    void 경로의_id가_숫자가_아니면_400_INVALID_REQUEST() throws Exception {
        mockMvc.perform(get(BASE + "/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void 없는_요청을_취소하면_404_NOT_FOUND() throws Exception {
        mockMvc.perform(post(BASE + "/{id}/cancel", 999999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void 없는_요청의_수량을_수정하면_404_NOT_FOUND() throws Exception {
        mockMvc.perform(patch(BASE + "/{id}/lines/{lineId}", 999999, 1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"requestedQuantity\": 5 }"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void 수정_가능한_요청에서_없는_라인을_수정하면_404_NOT_FOUND() throws Exception {
        long id = idOf(createOrder());

        mockMvc.perform(patch(BASE + "/{id}/lines/{lineId}", id, 999999)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"requestedQuantity\": 5 }"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void 취소된_요청은_없는_라인이어도_404가_아니라_409_INVALID_STATE다() throws Exception {
        long id = idOf(createOrder());
        mockMvc.perform(post(BASE + "/{id}/cancel", id)).andExpect(status().isOk());

        mockMvc.perform(patch(BASE + "/{id}/lines/{lineId}", id, 999999)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"requestedQuantity\": 5 }"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    @Test
    void 취소된_요청의_수량_수정은_409_INVALID_STATE() throws Exception {
        String created = createOrder();
        mockMvc.perform(post(BASE + "/{id}/cancel", idOf(created))).andExpect(status().isOk());

        mockMvc.perform(patch(BASE + "/{id}/lines/{lineId}", idOf(created), lineIdOf(created))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"requestedQuantity\": 5 }"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    @Test
    void 지원하지_않는_메서드는_405_METHOD_NOT_ALLOWED() throws Exception {
        mockMvc.perform(patch(BASE))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }
}
