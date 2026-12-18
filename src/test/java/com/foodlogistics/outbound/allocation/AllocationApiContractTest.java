package com.foodlogistics.outbound.allocation;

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
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 할당·해제·조회 API의 정상·실패·경계 응답을 HTTP 수준에서 확인한다. (#14)
// 수량 계산과 동시성은 서비스 테스트가 확인한다.
@SpringBootTest
@AutoConfigureMockMvc
@Import(AllocationTestConfig.class)
@Transactional
class AllocationApiContractTest {

    private static final String BASE = "/api/outbound-orders/{id}";
    private static final LocalDateTime REQUESTED_AT = LocalDateTime.now().plusDays(7);

    // 이 테스트는 도메인 API 동작을 검증한다.
    // 구독 접근 정책은 별도 테스트에서 확인하므로 여기서는 구독 서비스를 mock 처리한다.
    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    @Autowired
    ProductRepository productRepository;
    private Product product;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    OrganizationRepository organizationRepository;

    @Autowired
    CustomerRepository customerRepository;

    @Autowired
    OutboundOrderRepository outboundOrderRepository;

    @Autowired
    FakeAllocationStockPort stock;

    @Autowired
    UserRepository userRepository;

    private Organization organization;
    private Long orderId;
    // 할당·해제는 감사 로그를 남기므로 조직에 속한 실제 사용자가 필요하다.
    private Long userId;

    @BeforeEach
    void setUp() {
        stock.reset();
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "할당 API 조직"));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        Customer customer = customerRepository.save(Customer.create(organization, "C001", "테스트 출고처", null));
        OutboundOrder order = OutboundOrder.create(organization, customer, REQUESTED_AT);
        order.addLine(product, 10);
        orderId = outboundOrderRepository.save(order).getId();
        userId = userRepository.save(User.builder()
                .loginId("allocation-api-" + organization.getId())
                .encodedPassword("test-hash")
                .name("할당 테스트")
                .organization(organization)
                .build()).getId();
        login(organization.getId());
    }

    private void login(Long organizationId) {
        JwtPrincipal principal = new JwtPrincipal(userId, organizationId, "allocation-tester", List.of(new SimpleGrantedAuthority("ROLE_OUTBOUND_STAFF")));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    // 출고 담당이 아닌 역할로 바꾼다. 권한 거부는 보안 필터에서 일어난다.
    private void loginAsInboundStaff() {
        JwtPrincipal principal = new JwtPrincipal(2L, organization.getId(), "inbound-tester",
                List.of(new SimpleGrantedAuthority("ROLE_INBOUND_STAFF")));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    @Test
    void 다른_담당_역할은_할당이_403_FORBIDDEN() throws Exception {
        loginAsInboundStaff();

        mockMvc.perform(post(BASE + "/allocate", orderId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void 다른_담당_역할은_할당_해제가_403_FORBIDDEN() throws Exception {
        loginAsInboundStaff();

        mockMvc.perform(post(BASE + "/release", orderId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    private void lot(int quantity) {
        stock.addLot(1, 1, product.getId(), REQUESTED_AT.toLocalDate().plusDays(30), quantity);
    }

    @Test
    void 할당하고_조회하고_해제하면_모두_200이다() throws Exception {
        lot(10);

        mockMvc.perform(post(BASE + "/allocate", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ALLOCATED"))
                .andExpect(jsonPath("$.data.allocations[0].quantity").value(10));
        mockMvc.perform(get(BASE + "/allocations", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("ALLOCATED"));
        mockMvc.perform(post(BASE + "/release", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REQUESTED"))
                .andExpect(jsonPath("$.data.allocations[0].status").value("RELEASED"));
    }

    @Test
    void 재고가_1개_부족하면_200이고_WAITING_STOCK이다() throws Exception {
        lot(9);

        mockMvc.perform(post(BASE + "/allocate", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WAITING_STOCK"))
                .andExpect(jsonPath("$.data.allocations[0].quantity").value(9));
    }

    @Test
    void 할당이_없으면_조회는_빈_배열이고_해제는_409_INVALID_STATE다() throws Exception {
        mockMvc.perform(get(BASE + "/allocations", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        mockMvc.perform(post(BASE + "/release", orderId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    @Test
    void 없는_요청은_404_NOT_FOUND다() throws Exception {
        mockMvc.perform(post(BASE + "/allocate", 999999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mockMvc.perform(get(BASE + "/allocations", 999999))
                .andExpect(status().isNotFound());
        mockMvc.perform(post(BASE + "/release", 999999))
                .andExpect(status().isNotFound());
    }

    @Test
    void 다른_조직의_요청은_404_NOT_FOUND다() throws Exception {
        login(organization.getId() + 1000);

        mockMvc.perform(post(BASE + "/allocate", orderId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
}
