package com.foodlogistics.outbound.picking;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.RoleCode;
import com.foodlogistics.account.user.RoleRepository;
import com.foodlogistics.account.user.UserRole;
import com.foodlogistics.account.user.UserRoleRepository;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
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
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 피킹 담당자 변경 API(PATCH /api/picking-tasks/{id}/assignee)를 HTTP 수준에서 확인한다. (#9)
@SpringBootTest
@AutoConfigureMockMvc
@Import(AllocationTestConfig.class)
@Transactional
class PickingReassignApiTest {

    private static final String URL = "/api/picking-tasks/{id}/assignee";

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
    PickingRepository pickingRepository;
    @Autowired
    UserRepository userRepository;
    @Autowired
    RoleRepository roleRepository;
    @Autowired
    UserRoleRepository userRoleRepository;

    private Organization organization;
    private User worker;
    private User colleague;
    private PickingTask task;

    @BeforeEach
    void setUp() {
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "담당자 변경 API 조직"));
        Product product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        Customer customer = customerRepository.save(Customer.create(organization, "C001", "테스트 출고처", null));
        OutboundOrder order = OutboundOrder.create(organization, customer, LocalDateTime.now().plusDays(7));
        order.addLine(product, 10);
        outboundOrderRepository.save(order);
        worker = user("api-worker");
        colleague = user("api-colleague");
        task = PickingTask.create(order);
        ReflectionTestUtils.setField(task, "status", PickingStatus.IN_PROGRESS);
        ReflectionTestUtils.setField(task, "assignee", worker);
        pickingRepository.save(task);
        login("ROLE_ORG_ADMIN");
    }

    @Test
    void 관리자는_진행_중인_작업의_담당자를_바꾼다() throws Exception {
        reassign(colleague.getId())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(task.getId()))
                .andExpect(jsonPath("$.data.pickingStatus").value("IN_PROGRESS"));
    }

    @Test
    void 출고_담당_직원은_바꿀_수_없다() throws Exception {
        login("ROLE_OUTBOUND_STAFF");
        reassign(colleague.getId()).andExpect(status().isForbidden());
    }

    @Test
    void 담당자_ID가_없으면_400이다() throws Exception {
        mockMvc.perform(patch(URL, task.getId()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 없는_사용자는_404이다() throws Exception {
        reassign(999_999L)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND_USER"));
    }

    @Test
    void 현재_담당자에게_넘기면_400이다() throws Exception {
        reassign(worker.getId())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 진행_중이_아닌_작업은_409이다() throws Exception {
        ReflectionTestUtils.setField(task, "status", PickingStatus.PENDING);
        reassign(colleague.getId())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    @Test
    void 없는_작업은_404이다() throws Exception {
        mockMvc.perform(patch(URL, 999_999L).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\":" + colleague.getId() + "}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void 출고_직원이나_조직_관리자가_아니면_담당자로_지정할_수_없다() throws Exception {
        User stocker = userRepository.save(User.builder().loginId("api-stocker-" + organization.getId())
                .encodedPassword("test-hash").name("재고 직원").organization(organization).build());
        userRoleRepository.save(new UserRole(stocker, roleRepository.findByRoleCode(RoleCode.INVENTORY_STAFF)));

        reassign(stocker.getId())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.message").value("출고 직원이나 조직 관리자만 담당자로 지정할 수 있습니다."));
        assertThat(task.getAssignee().getId()).isEqualTo(worker.getId());
    }

    // 담당자 후보 조회
    @Test
    void 관리자는_담당자_후보를_이름순으로_한_번씩_본다() throws Exception {
        userRoleRepository.save(new UserRole(colleague, roleRepository.findByRoleCode(RoleCode.ORG_ADMIN)));
        User stocker = userRepository.save(User.builder().loginId("api-stocker-" + organization.getId())
                .encodedPassword("test-hash").name("재고 직원").organization(organization).build());
        userRoleRepository.save(new UserRole(stocker, roleRepository.findByRoleCode(RoleCode.INVENTORY_STAFF)));

        mockMvc.perform(get("/api/picking-tasks/assignees"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value(colleague.getId()))
                .andExpect(jsonPath("$.data[1].id").value(worker.getId()));
    }

    @Test
    void 출고_담당_직원은_담당자_후보를_볼_수_없다() throws Exception {
        login("ROLE_OUTBOUND_STAFF");
        mockMvc.perform(get("/api/picking-tasks/assignees")).andExpect(status().isForbidden());
    }

    private ResultActions reassign(Long assigneeId) throws Exception {
        return mockMvc.perform(patch(URL, task.getId()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"assigneeId\":" + assigneeId + "}"));
    }

    private User user(String loginId) {
        User saved = userRepository.save(User.builder().loginId(loginId + "-" + organization.getId())
                .encodedPassword("test-hash").name(loginId).organization(organization).build());
        userRoleRepository.save(new UserRole(saved, roleRepository.findByRoleCode(RoleCode.OUTBOUND_STAFF)));
        return saved;
    }

    private void login(String role) {
        JwtPrincipal principal = new JwtPrincipal(worker.getId(), organization.getId(), "reassign-tester",
                List.of(new SimpleGrantedAuthority(role)));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }
}
