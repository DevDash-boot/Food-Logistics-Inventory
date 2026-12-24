package com.foodlogistics.outbound.picking;

import com.foodlogistics.common.DisableForeignKeys;
import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.outbound.allocation.Allocation;
import com.foodlogistics.outbound.allocation.AllocationFixture;
import com.foodlogistics.outbound.allocation.AllocationRepository;
import com.foodlogistics.outbound.allocation.AllocationTestConfig;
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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 생산성 일자별 추이 API(GET /api/picking-tasks/productivity/daily)를 HTTP 수준에서 확인한다. (#9)
@SpringBootTest
@AutoConfigureMockMvc
@Import(AllocationTestConfig.class)
@Transactional
@DisableForeignKeys
class PickingDailyProductivityApiTest {
    @jakarta.persistence.PersistenceContext
    jakarta.persistence.EntityManager em;


    private static final String URL = "/api/picking-tasks/productivity/daily";

    // 구독 접근 정책은 별도 테스트에서 확인한다
    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    OrganizationRepository organizationRepository;
    @Autowired
    CustomerRepository customerRepository;
    @Autowired
    ProductRepository productRepository;
    @Autowired
    OutboundOrderRepository outboundOrderRepository;
    @Autowired
    AllocationRepository allocationRepository;
    @Autowired
    PickingRepository pickingRepository;
    @Autowired
    UserRepository userRepository;

    private Organization organization;
    private Product product;
    private Customer customer;
    private User worker;
    private User colleague;

    @BeforeEach
    void setUp() {
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "일자별 추이 API 조직"));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        customer = customerRepository.save(Customer.create(organization, "C001", "테스트 출고처", null));
        worker = user("api-daily-worker");
        colleague = user("api-daily-colleague");
        task(worker, LocalDateTime.of(2026, 12, 10, 9, 0), LocalDateTime.of(2026, 12, 10, 9, 10));
        task(colleague, LocalDateTime.of(2026, 12, 10, 10, 0), LocalDateTime.of(2026, 12, 10, 10, 20));
        login("ROLE_OUTBOUND_STAFF");
    }

    @Test
    void 날짜별_추이를_빈_날을_채워_돌려준다() throws Exception {
        mockMvc.perform(get(URL).param("from", "2026-12-10").param("to", "2026-12-11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].date").value("2026-12-10"))
                .andExpect(jsonPath("$.data[0].completedCount").value(2))
                .andExpect(jsonPath("$.data[0].averageSeconds").value(900))
                .andExpect(jsonPath("$.data[1].date").value("2026-12-11"))
                .andExpect(jsonPath("$.data[1].completedCount").value(0));
    }

    @Test
    void assigneeId를_주면_그_작업자만_센다() throws Exception {
        // 로그인한 사용자(작업자)와 무관하게 요청한 assigneeId 기준이어야 한다
        mockMvc.perform(get(URL).param("from", "2026-12-10").param("to", "2026-12-10")
                        .param("assigneeId", colleague.getId().toString()))
                .andExpect(jsonPath("$.data[0].completedCount").value(1))
                .andExpect(jsonPath("$.data[0].averageSeconds").value(1200));
    }

    @Test
    void assigneeId를_생략하면_로그인한_사용자와_상관없이_전체를_센다() throws Exception {
        mockMvc.perform(get(URL).param("from", "2026-12-10").param("to", "2026-12-10"))
                .andExpect(jsonPath("$.data[0].completedCount").value(2));
    }

    @Test
    void 관리자도_조회할_수_있다() throws Exception {
        login("ROLE_ORG_ADMIN");
        mockMvc.perform(get(URL).param("from", "2026-12-10").param("to", "2026-12-10"))
                .andExpect(status().isOk());
    }

    @Test
    void 출고_담당이_아니면_403이다() throws Exception {
        login("ROLE_INVENTORY_STAFF");
        mockMvc.perform(get(URL).param("from", "2026-12-10").param("to", "2026-12-10"))
                .andExpect(status().isForbidden());
    }

    @Test
    void 기간이_없거나_역전되거나_길면_400이다() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(URL).param("from", "2026-12-10"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(URL).param("from", "2026-12-11").param("to", "2026-12-10"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(URL).param("from", "2026-01-01").param("to", "2026-04-03"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 날짜_형식이_틀리면_400이다() throws Exception {
        mockMvc.perform(get(URL).param("from", "20261210").param("to", "2026-12-10"))
                .andExpect(status().isBadRequest());
    }

    private void task(User assignee, LocalDateTime startedAt, LocalDateTime completedAt) {
        OutboundOrder order = OutboundOrder.create(organization, customer, LocalDateTime.now().plusDays(7));
        order.addLine(product, 100);
        outboundOrderRepository.save(order);
        PickingTask task = PickingTask.create(order);
        task.addLine(allocationRepository.save(AllocationFixture.create(em, order, order.getLines().get(0), 10)));
        ReflectionTestUtils.setField(task, "status", PickingStatus.COMPLETED);
        ReflectionTestUtils.setField(task, "assignee", assignee);
        ReflectionTestUtils.setField(task, "startedAt", startedAt);
        ReflectionTestUtils.setField(task, "completedAt", completedAt);
        pickingRepository.save(task);
        task.getLines().get(0).pick(10, null);
        pickingRepository.flush();
    }

    private User user(String loginId) {
        return userRepository.save(User.builder().loginId(loginId + "-" + organization.getId())
                .encodedPassword("test-hash").name(loginId).organization(organization).build());
    }

    private void login(String role) {
        JwtPrincipal principal = new JwtPrincipal(worker.getId(), organization.getId(), "daily-tester",
                List.of(new SimpleGrantedAuthority(role)));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }
}
