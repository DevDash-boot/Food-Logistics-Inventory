package com.foodlogistics.outbound.allocation;

import com.foodlogistics.common.DisableForeignKeys;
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
import org.springframework.http.MediaType;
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
@DisableForeignKeys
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

    // 전부 할당되지 않으면 피킹 작업이 없어 LOT 번호를 할당 응답에서만 볼 수 있다
    @Test
    void 재고가_모자라_대기_중이어도_할당_결과에_LOT_번호가_있다() throws Exception {
        lot(4);

        mockMvc.perform(post(BASE + "/allocate", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WAITING_STOCK"))
                .andExpect(jsonPath("$.data.allocations[0].lotNumber").value("LOT-1"));

        mockMvc.perform(get(BASE + "/allocations", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].quantity").value(4))
                .andExpect(jsonPath("$.data[0].lotNumber").value("LOT-1"));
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

    // ---------- 할당 미리 보기 ----------

    @Test
    void 미리_보기는_저장_없이_200으로_LOT별_계산_결과를_준다() throws Exception {
        lot(10);

        mockMvc.perform(get(BASE + "/allocation-preview", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outboundOrderId").value(orderId))
                .andExpect(jsonPath("$.data.fullyAllocatable").value(true))
                .andExpect(jsonPath("$.data.calculatedAt").isNotEmpty())
                .andExpect(jsonPath("$.data.lines[0].requestedQuantity").value(10))
                .andExpect(jsonPath("$.data.lines[0].allocatableQuantity").value(10))
                .andExpect(jsonPath("$.data.lines[0].shortage").value(0))
                .andExpect(jsonPath("$.data.lines[0].picks[0].inventoryLotId").value(1))
                .andExpect(jsonPath("$.data.lines[0].picks[0].quantity").value(10))
                .andExpect(jsonPath("$.data.lines[0].picks[0].fefoRank").value(1))
                .andExpect(jsonPath("$.data.lines[0].picks[0].remainingDays").isNumber())
                .andExpect(jsonPath("$.data.lines[0].picks[0].expirationDate").isNotEmpty());
        // 아무것도 저장하지 않았으므로 할당 조회는 비어 있고 재고도 그대로다.
        mockMvc.perform(get(BASE + "/allocations", orderId))
                .andExpect(jsonPath("$.data").isEmpty());
        org.assertj.core.api.Assertions.assertThat(stock.balance(1).getAllocated()).isZero();
    }

    @Test
    void 재고가_모자라면_미리_보기는_부족분을_알려_준다() throws Exception {
        lot(9);

        mockMvc.perform(get(BASE + "/allocation-preview", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fullyAllocatable").value(false))
                .andExpect(jsonPath("$.data.lines[0].allocatableQuantity").value(9))
                .andExpect(jsonPath("$.data.lines[0].shortage").value(1));
    }

    @Test
    void 이미_할당된_요청의_미리_보기는_409_INVALID_STATE다() throws Exception {
        lot(10);
        mockMvc.perform(post(BASE + "/allocate", orderId)).andExpect(status().isOk());

        mockMvc.perform(get(BASE + "/allocation-preview", orderId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    @Test
    void 미리_보기도_없는_요청은_404이고_다른_조직의_요청은_404다() throws Exception {
        mockMvc.perform(get(BASE + "/allocation-preview", 999999))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        login(organization.getId() + 1000);
        mockMvc.perform(get(BASE + "/allocation-preview", orderId))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    // ---------- 일괄 할당 ----------

    private static final String BATCH = "/api/outbound-orders/allocate-batch";

    private org.springframework.test.web.servlet.ResultActions batch(String body) throws Exception {
        return mockMvc.perform(post(BATCH).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void 일괄_할당은_200으로_항목별_결과와_건수를_준다() throws Exception {
        lot(10);

        batch("{\"outboundOrderIds\":[" + orderId + ",999999]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.requested").value(2))
                .andExpect(jsonPath("$.data.allocated").value(1))
                .andExpect(jsonPath("$.data.waiting").value(0))
                .andExpect(jsonPath("$.data.skipped").value(1))
                .andExpect(jsonPath("$.data.failed").value(0))
                .andExpect(jsonPath("$.data.items[0].outboundOrderId").value(orderId))
                .andExpect(jsonPath("$.data.items[0].outcome").value("ALLOCATED"))
                .andExpect(jsonPath("$.data.items[0].allocatedQuantity").value(10))
                .andExpect(jsonPath("$.data.items[1].outcome").value("SKIPPED"));
    }

    @Test
    void 재고가_모자란_일괄_할당도_200이고_WAITING_STOCK이다() throws Exception {
        lot(9);

        batch("{\"outboundOrderIds\":[" + orderId + "]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.waiting").value(1))
                .andExpect(jsonPath("$.data.items[0].outcome").value("WAITING_STOCK"))
                .andExpect(jsonPath("$.data.items[0].allocatedQuantity").value(9));
    }

    @Test
    void 일괄_할당_id_목록이_비었거나_50건을_넘으면_400이다() throws Exception {
        batch("{\"outboundOrderIds\":[]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        batch("{}")
                .andExpect(status().isBadRequest());
        String tooMany = java.util.stream.LongStream.rangeClosed(1, 51)
                .mapToObj(String::valueOf).collect(java.util.stream.Collectors.joining(","));
        batch("{\"outboundOrderIds\":[" + tooMany + "]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 일괄_할당_id에_null이_있으면_400이다() throws Exception {
        batch("{\"outboundOrderIds\":[null]}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void 다른_담당_역할은_일괄_할당이_403_FORBIDDEN() throws Exception {
        loginAsInboundStaff();

        batch("{\"outboundOrderIds\":[" + orderId + "]}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void 다른_조직의_요청은_일괄_할당에서_건너뛴다() throws Exception {
        lot(10);
        login(organization.getId() + 1000);

        batch("{\"outboundOrderIds\":[" + orderId + "]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.skipped").value(1))
                .andExpect(jsonPath("$.data.items[0].outcome").value("SKIPPED"));
    }
}
