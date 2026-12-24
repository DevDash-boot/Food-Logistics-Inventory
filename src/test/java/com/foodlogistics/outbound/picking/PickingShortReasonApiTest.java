package com.foodlogistics.outbound.picking;

import com.foodlogistics.common.DisableForeignKeys;
import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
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

// 부족 사유 통계 API(GET /api/picking-tasks/short-reasons)를 HTTP 수준에서 확인한다. (#9)
@SpringBootTest
@AutoConfigureMockMvc
@Import(AllocationTestConfig.class)
@Transactional
@DisableForeignKeys
class PickingShortReasonApiTest {
    @jakarta.persistence.PersistenceContext
    jakarta.persistence.EntityManager em;


    private static final String URL = "/api/picking-tasks/short-reasons";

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

    private Organization organization;

    @BeforeEach
    void setUp() {
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "부족 사유 API 조직"));
        Product product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        Customer customer = customerRepository.save(Customer.create(organization, "C001", "테스트 출고처", null));
        OutboundOrder order = OutboundOrder.create(organization, customer, LocalDateTime.now().plusDays(7));
        order.addLine(product, 100);
        outboundOrderRepository.save(order);
        PickingTask task = PickingTask.create(order);
        task.addLine(allocationRepository.save(AllocationFixture.create(em, order, order.getLines().get(0), 10)));
        task.addLine(allocationRepository.save(AllocationFixture.create(em, order, order.getLines().get(0), 10)));
        ReflectionTestUtils.setField(task, "status", PickingStatus.COMPLETED);
        ReflectionTestUtils.setField(task, "completedAt", LocalDateTime.of(2026, 12, 10, 10, 0));
        pickingRepository.save(task);
        task.getLines().get(0).pick(6, "재고 없음");
        task.getLines().get(1).pick(9, "재고 없음");
        pickingRepository.flush();
        login("ROLE_OUTBOUND_STAFF");
    }

    @Test
    void 사유별_통계를_돌려준다() throws Exception {
        mockMvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].reason").value("재고 없음"))
                .andExpect(jsonPath("$.data[0].lineCount").value(2))
                .andExpect(jsonPath("$.data[0].shortQuantity").value(5));
    }

    @Test
    void 기간을_지정하면_그_기간만_센다() throws Exception {
        mockMvc.perform(get(URL).param("from", "2026-12-10").param("to", "2026-12-10"))
                .andExpect(jsonPath("$.data.length()").value(1));
        mockMvc.perform(get(URL).param("from", "2026-12-11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void 관리자도_조회할_수_있다() throws Exception {
        login("ROLE_ORG_ADMIN");
        mockMvc.perform(get(URL)).andExpect(status().isOk());
    }

    @Test
    void 출고_담당이_아니면_403이다() throws Exception {
        login("ROLE_INVENTORY_STAFF");
        mockMvc.perform(get(URL)).andExpect(status().isForbidden());
    }

    @Test
    void 시작일이_종료일보다_늦으면_400이다() throws Exception {
        mockMvc.perform(get(URL).param("from", "2026-12-11").param("to", "2026-12-10"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 날짜_형식이_틀리면_400이다() throws Exception {
        mockMvc.perform(get(URL).param("from", "20261210"))
                .andExpect(status().isBadRequest());
    }

    private void login(String role) {
        JwtPrincipal principal = new JwtPrincipal(1L, organization.getId(), "short-reason-tester",
                List.of(new SimpleGrantedAuthority(role)));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }
}
