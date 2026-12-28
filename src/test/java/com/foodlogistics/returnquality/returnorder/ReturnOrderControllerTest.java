package com.foodlogistics.returnquality.returnorder;

import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "JWT_SECRET=0123456789012345678901234567890123456789012345678901234567890123"
})
@AutoConfigureMockMvc
@Transactional
class ReturnOrderControllerTest {

    private static final String BASE = "/api/returns";

    // 이 테스트는 도메인 API 동작을 검증한다.
    // 구독 접근 정책은 별도 테스트에서 확인하므로 여기서는 구독 서비스를 mock 처리한다.
    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private OutboundOrderRepository outboundOrderRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private jakarta.persistence.EntityManager entityManager;

    @Autowired
    private org.springframework.transaction.support.TransactionTemplate tx;

    private Long productId;

    private Organization organization;
    private Organization otherOrganization;
    private User inspector;

    @BeforeEach
    void setUp() {
        organization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "반품 테스트 조직")
        );
        otherOrganization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "다른 테스트 조직")
        );
        productId = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build()).getId();
        inspector = userRepository.save(
                new User(null, "return-controller-inspector", "encoded-password",
                        "검수 담당자", organization, UserStatus.ACTIVE)
        );
    }

    @Test
    void 반품을_접수하면_201과_공통_응답을_준다() throws Exception {
        OutboundOrder outbound = createShippedOutbound(organization, productId, 5);

        mockMvc.perform(post(BASE)
                        .with(asUser(inspector.getId(), organization.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(returnRequest(outbound.getId(), productId, 2)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").isNumber())
                .andExpect(jsonPath("$.data.outboundOrderId").value(outbound.getId()))
                .andExpect(jsonPath("$.data.status").value("REQUESTED"))
                .andExpect(jsonPath("$.data.lines[0].productId").value(productId.intValue()))
                .andExpect(jsonPath("$.data.lines[0].quantity").value(2))
                .andExpect(jsonPath("$.message").value("성공"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void 목록과_상세를_조회하면_200과_반품_정보를_준다() throws Exception {
        OutboundOrder outbound = createShippedOutbound(organization, productId, 5);
        String response = mockMvc.perform(post(BASE)
                        .with(asUser(inspector.getId(), organization.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(returnRequest(outbound.getId(), productId, 2)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        long returnId = ((Number) JsonPath.read(response, "$.data.id")).longValue();

        mockMvc.perform(get(BASE)
                        .with(asUser(inspector.getId(), organization.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].id").value(returnId))
                .andExpect(jsonPath("$.data.content[0].status").value("REQUESTED"));

        mockMvc.perform(get(BASE + "/" + returnId)
                        .with(asUser(inspector.getId(), organization.getId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(returnId))
                .andExpect(jsonPath("$.data.outboundOrderId").value(outbound.getId()))
                .andExpect(jsonPath("$.data.lines[0].quantity").value(2));
    }

    @Test
    void 검수_판정을_등록하면_201과_검수_결과를_준다() throws Exception {
        OutboundOrder outbound = createShippedOutbound(organization, productId, 5);
        long returnId = registerReturn(outbound);

        mockMvc.perform(post(BASE + "/" + returnId + "/inspection")
                        .with(asUser(inspector.getId(), organization.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "result": "RESTOCKABLE",
                                  "note": "재판매 가능"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.result").value("RESTOCKABLE"))
                .andExpect(jsonPath("$.data.inspectedBy").value(inspector.getId()))
                .andExpect(jsonPath("$.data.inspectedAt").exists())
                .andExpect(jsonPath("$.data.note").value("재판매 가능"));
    }

    @Test
    void 잘못된_접수_요청은_400을_준다() throws Exception {
        mockMvc.perform(post(BASE)
                        .with(asUser(inspector.getId(), organization.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "outboundOrderId": 1,
                                  "reason": "",
                                  "lines": []
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 다른_조직의_반품_상세는_404를_준다() throws Exception {
        OutboundOrder outbound = createShippedOutbound(organization, productId, 5);
        long returnId = registerReturn(outbound);

        mockMvc.perform(get(BASE + "/" + returnId)
                        .with(asUser(999L, otherOrganization.getId())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    private long registerReturn(OutboundOrder outbound) throws Exception {
        String response = mockMvc.perform(post(BASE)
                        .with(asUser(inspector.getId(), organization.getId()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(returnRequest(outbound.getId(), productId, 1)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return ((Number) JsonPath.read(response, "$.data.id")).longValue();
    }

    @Test
    void 다른_담당_역할은_반품_접수가_403_FORBIDDEN() throws Exception {
        JwtPrincipal principal = new JwtPrincipal(
                inspector.getId(),
                organization.getId(),
                "outbound-user",
                List.of(new SimpleGrantedAuthority("ROLE_OUTBOUND_STAFF"))
        );

        mockMvc.perform(post(BASE)
                        .with(authentication(new UsernamePasswordAuthenticationToken(
                                principal, null, principal.authorities())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(returnRequest(1L, productId, 1)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void 다른_담당_역할은_반품_검수가_403_FORBIDDEN() throws Exception {
        JwtPrincipal principal = new JwtPrincipal(
                inspector.getId(),
                organization.getId(),
                "outbound-user",
                List.of(new SimpleGrantedAuthority("ROLE_OUTBOUND_STAFF"))
        );

        // 권한 거부는 조회 전에 일어나므로 반품 건이 없어도 된다.
        mockMvc.perform(post(BASE + "/{id}/inspection", 1L)
                        .with(authentication(new UsernamePasswordAuthenticationToken(
                                principal, null, principal.authorities())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\": \"RESTOCKABLE\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void 품질담당자는_반품_폐기를_할_수_없다() throws Exception {
        JwtPrincipal principal = new JwtPrincipal(
                inspector.getId(),
                organization.getId(),
                "quality-user",
                List.of(new SimpleGrantedAuthority("ROLE_QUALITY_STAFF"))
        );

        mockMvc.perform(post(BASE + "/{id}/dispose", 1L)
                        .with(authentication(new UsernamePasswordAuthenticationToken(
                                principal, null, principal.authorities())))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {
                              "quantity": 1,
                              "reason": "폐기 테스트"
                            }
                            """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    private OutboundOrder createShippedOutbound(
            Organization owner,
            Long productId,
            int quantity
    ) {
        Customer customer = customerRepository.save(
                Customer.create(
                        owner,
                        UUID.randomUUID().toString(),
                        "반품 테스트 출고처",
                        null
                )
        );

        OutboundOrder outbound = OutboundOrder.create(
                owner, customer, LocalDateTime.now()
        );

        outbound.addLine(productRepository.getReferenceById(productId), quantity);
        ReflectionTestUtils.setField(outbound, "status", OutboundStatus.SHIPPED);

        OutboundOrder saved = outboundOrderRepository.save(outbound);

        // 실제 출고 수량 검증에 사용할 거래 이력을 준비한다.
        ReturnShipmentFixture.saveShipment(
                entityManager,
                tx,
                owner.getId(),
                inspector.getId(),
                saved.getId(),
                productId,
                quantity
        );

        return saved;
    }
    private String returnRequest(
            Long outboundOrderId,
            Long productId,
            int quantity
    ) {
        return """
                {
                  "outboundOrderId": %d,
                  "reason": "테스트 반품",
                  "lines": [
                    {
                      "productId": %d,
                      "quantity": %d
                    }
                  ]
                }
                """.formatted(outboundOrderId, productId, quantity);
    }

    private RequestPostProcessor asUser(Long userId, Long organizationId) {
        JwtPrincipal principal = new JwtPrincipal(
                userId,
                organizationId,
                "test-user",
                List.of(new SimpleGrantedAuthority("ROLE_QUALITY_STAFF"))
        );

        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(
                        principal,
                        null,
                        principal.authorities()
                );

        return authentication(auth);
    }
}