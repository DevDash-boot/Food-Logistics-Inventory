package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 출고 요청 목록의 우선순위 필터를 HTTP 수준에서 확인한다. (#9)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OutboundOrderPriorityFilterApiTest {

    private static final String BASE = "/api/outbound-orders";
    private static final LocalDateTime REQUESTED_AT = LocalDateTime.now().plusDays(7);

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

    private Organization organization;
    private Customer customer;
    private Product product;

    @BeforeEach
    void setUp() {
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "우선순위 필터 조직"));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        customer = customerRepository.save(Customer.create(organization, "C001", "테스트 출고처", null));
        login(organization.getId());
    }

    @Test
    void 우선순위를_지정하면_그_우선순위의_요청만_나온다() throws Exception {
        Long high1 = order(OutboundPriority.HIGH, OutboundStatus.REQUESTED);
        Long high2 = order(OutboundPriority.HIGH, OutboundStatus.WAITING_STOCK);
        order(OutboundPriority.NORMAL, OutboundStatus.REQUESTED);
        order(OutboundPriority.LOW, OutboundStatus.REQUESTED);

        list("priority", "HIGH")
                .andExpect(status().isOk())
                // 총 건수도 같은 조건으로 센다
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.content[?(@.id == " + high1 + ")].priority").value("HIGH"))
                .andExpect(jsonPath("$.data.content[?(@.id == " + high2 + ")].priority").value("HIGH"));
        list("priority", "LOW").andExpect(jsonPath("$.data.totalElements").value(1));
        list("priority", "NORMAL").andExpect(jsonPath("$.data.totalElements").value(1));
    }

    @Test
    void 우선순위를_생략하면_전체가_나온다() throws Exception {
        order(OutboundPriority.HIGH, OutboundStatus.REQUESTED);
        order(OutboundPriority.NORMAL, OutboundStatus.REQUESTED);
        order(OutboundPriority.LOW, OutboundStatus.REQUESTED);

        mockMvc.perform(get(BASE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(3));
    }

    @Test
    void 상태와_우선순위를_함께_걸면_둘_다_맞는_요청만_나온다() throws Exception {
        Long highWaiting = order(OutboundPriority.HIGH, OutboundStatus.WAITING_STOCK);
        order(OutboundPriority.HIGH, OutboundStatus.REQUESTED);
        order(OutboundPriority.NORMAL, OutboundStatus.WAITING_STOCK);

        mockMvc.perform(get(BASE).param("status", "WAITING_STOCK").param("priority", "HIGH"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(highWaiting));
    }

    @Test
    void 페이지를_나눠도_총_건수는_필터_조건과_같다() throws Exception {
        for (int i = 0; i < 3; i++) {
            order(OutboundPriority.HIGH, OutboundStatus.REQUESTED);
        }
        order(OutboundPriority.LOW, OutboundStatus.REQUESTED);

        mockMvc.perform(get(BASE).param("priority", "HIGH").param("page", "0").param("size", "2"))
                .andExpect(jsonPath("$.data.content.length()").value(2))
                .andExpect(jsonPath("$.data.totalElements").value(3));
    }

    @Test
    void 다른_조직의_요청은_나오지_않는다() throws Exception {
        Organization other = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));
        Customer otherCustomer = customerRepository.save(Customer.create(other, "C001", "다른 출고처", null));
        OutboundOrder otherOrder = OutboundOrder.create(other, otherCustomer, REQUESTED_AT);
        otherOrder.addLine(product, 10);
        otherOrder.changePriority(OutboundPriority.HIGH);
        outboundOrderRepository.save(otherOrder);
        order(OutboundPriority.HIGH, OutboundStatus.REQUESTED);

        list("priority", "HIGH").andExpect(jsonPath("$.data.totalElements").value(1));
    }

    @Test
    void sort가_priority이면_상_중_하_순이고_desc는_반대다() throws Exception {
        Long low = order(OutboundPriority.LOW, OutboundStatus.REQUESTED);
        Long high = order(OutboundPriority.HIGH, OutboundStatus.REQUESTED);
        Long normal = order(OutboundPriority.NORMAL, OutboundStatus.REQUESTED);

        expectOrder(mockMvc.perform(get(BASE).param("sort", "priority,asc")), high, normal, low);
        expectOrder(mockMvc.perform(get(BASE).param("sort", "priority")), high, normal, low);
        expectOrder(mockMvc.perform(get(BASE).param("sort", "priority,desc")), low, normal, high);
    }

    @Test
    void 우선순위_정렬은_필터와_페이징과_함께_쓸_수_있다() throws Exception {
        order(OutboundPriority.LOW, OutboundStatus.REQUESTED);
        Long first = order(OutboundPriority.HIGH, OutboundStatus.REQUESTED);
        Long second = order(OutboundPriority.HIGH, OutboundStatus.REQUESTED);
        Long third = order(OutboundPriority.HIGH, OutboundStatus.REQUESTED);

        mockMvc.perform(get(BASE).param("priority", "HIGH").param("sort", "priority,asc")
                        .param("page", "0").param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.content[0].id").value(first))
                .andExpect(jsonPath("$.data.content[1].id").value(second));
        mockMvc.perform(get(BASE).param("priority", "HIGH").param("sort", "priority,asc")
                        .param("page", "1").param("size", "2"))
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(third));
    }

    @Test
    void 다른_sort는_기존처럼_동작하고_허용하지_않은_필드는_400이다() throws Exception {
        Long old = order(OutboundPriority.LOW, OutboundStatus.REQUESTED);
        Long recent = order(OutboundPriority.HIGH, OutboundStatus.REQUESTED);

        expectOrder(mockMvc.perform(get(BASE).param("sort", "id,desc")), recent, old);
        mockMvc.perform(get(BASE).param("sort", "status,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 없는_우선순위_값은_400이다() throws Exception {
        list("priority", "URGENT")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    private void expectOrder(ResultActions actions, Long... ids) throws Exception {
        actions.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(ids.length));
        for (int i = 0; i < ids.length; i++) {
            actions.andExpect(jsonPath("$.data.content[" + i + "].id").value(ids[i]));
        }
    }

    private ResultActions list(String name, String value) throws Exception {
        return mockMvc.perform(get(BASE).param(name, value));
    }

    private Long order(OutboundPriority priority, OutboundStatus status) {
        OutboundOrder order = OutboundOrder.create(organization, customer, REQUESTED_AT);
        order.addLine(product, 10);
        order.changePriority(priority);
        ReflectionTestUtils.setField(order, "status", status);
        return outboundOrderRepository.save(order).getId();
    }

    private void login(Long organizationId) {
        JwtPrincipal principal = new JwtPrincipal(1L, organizationId, "filter-tester",
                List.of(new SimpleGrantedAuthority("ROLE_OUTBOUND_STAFF")));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }
}
