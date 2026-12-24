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

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 소요 시간 이상 감지 API 테스트
@SpringBootTest
@AutoConfigureMockMvc
@Import(AllocationTestConfig.class)
@Transactional
@DisableForeignKeys
class PickingDelayApiTest {
    @jakarta.persistence.PersistenceContext
    jakarta.persistence.EntityManager em;


    private static final String STALLED = "/api/picking-tasks/stalled";
    private static final String SLOW = "/api/picking-tasks/slow";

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

    @Autowired
    Clock outboundClock;

    @BeforeEach
    void setUp() {
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "소요 시간 API 조직"));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        customer = customerRepository.save(Customer.create(organization, "C001", "테스트 출고처", null));
        worker = user("api-delay-worker");
        colleague = user("api-delay-colleague");
        login("ROLE_OUTBOUND_STAFF");
    }

    @Test
    void 방치된_작업을_기본_60분_기준으로_돌려준다() throws Exception {
        LocalDateTime now = LocalDateTime.now(outboundClock);
        task(worker, PickingStatus.IN_PROGRESS, now.minusMinutes(120), null);
        task(colleague, PickingStatus.IN_PROGRESS, now.minusMinutes(10), null);

        mockMvc.perform(get(STALLED))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].assigneeId").value(worker.getId()))
                .andExpect(jsonPath("$.data[0].assigneeName").value("api-delay-worker"));
        mockMvc.perform(get(STALLED).param("minutes", "5"))
                .andExpect(jsonPath("$.data.length()").value(2));
    }

    @Test
    void 방치_기준_분이_1보다_작으면_400이다() throws Exception {
        mockMvc.perform(get(STALLED).param("minutes", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(STALLED).param("minutes", "abc")).andExpect(status().isBadRequest());
    }

    @Test
    void 지연_완료_작업을_기본_2배_기준으로_돌려준다() throws Exception {
        for (int i = 0; i < 3; i++) {
            task(worker, PickingStatus.COMPLETED, LocalDateTime.of(2026, 12, 10, 9, 0), LocalDateTime.of(2026, 12, 10, 9, 10));
        }
        task(colleague, PickingStatus.COMPLETED, LocalDateTime.of(2026, 12, 10, 10, 0), LocalDateTime.of(2026, 12, 10, 11, 0));

        mockMvc.perform(get(SLOW).param("from", "2026-12-10").param("to", "2026-12-10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].assigneeId").value(colleague.getId()))
                .andExpect(jsonPath("$.data[0].durationSeconds").value(3600))
                .andExpect(jsonPath("$.data[0].averageSeconds").value(1350));
        mockMvc.perform(get(SLOW).param("from", "2026-12-10").param("to", "2026-12-10").param("factor", "3.0"))
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void 지연_조회의_기간과_배수가_잘못되면_400이다() throws Exception {
        mockMvc.perform(get(SLOW)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(SLOW).param("from", "2026-12-11").param("to", "2026-12-10"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(SLOW).param("from", "2026-01-01").param("to", "2026-04-03"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(SLOW).param("from", "2026-12-10").param("to", "2026-12-10").param("factor", "1.0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(get(SLOW).param("from", "20261210").param("to", "2026-12-10"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 관리자는_조회할_수_있고_출고_담당이_아니면_403이다() throws Exception {
        login("ROLE_ORG_ADMIN");
        mockMvc.perform(get(STALLED)).andExpect(status().isOk());
        mockMvc.perform(get(SLOW).param("from", "2026-12-10").param("to", "2026-12-10")).andExpect(status().isOk());

        login("ROLE_INVENTORY_STAFF");
        mockMvc.perform(get(STALLED)).andExpect(status().isForbidden());
        mockMvc.perform(get(SLOW).param("from", "2026-12-10").param("to", "2026-12-10")).andExpect(status().isForbidden());
    }

    private void task(User assignee, PickingStatus status, LocalDateTime startedAt, LocalDateTime completedAt) {
        OutboundOrder order = OutboundOrder.create(organization, customer, LocalDateTime.now().plusDays(7));
        order.addLine(product, 100);
        outboundOrderRepository.save(order);
        PickingTask task = PickingTask.create(order);
        task.addLine(allocationRepository.save(AllocationFixture.create(em, order, order.getLines().get(0), 10)));
        ReflectionTestUtils.setField(task, "status", status);
        ReflectionTestUtils.setField(task, "assignee", assignee);
        ReflectionTestUtils.setField(task, "startedAt", startedAt);
        ReflectionTestUtils.setField(task, "completedAt", completedAt);
        pickingRepository.save(task);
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
