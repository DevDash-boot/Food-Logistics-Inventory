package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 출고 현황 요약 API를 HTTP 수준에서 확인한다. (#8)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OutboundOrderSummaryApiTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    // 자정 근처에 돌려도 결과가 같도록 현재 시각을 고정한다
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 17, 15, 0);
    private static final LocalDateTime TODAY = NOW.toLocalDate().atStartOfDay();

    @MockitoBean(name = "outboundClock")
    Clock outboundClock;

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

    private Organization organization;
    private Customer customer;

    @BeforeEach
    void setUp() {
        when(outboundClock.instant()).thenReturn(NOW.atZone(ZONE).toInstant());
        when(outboundClock.getZone()).thenReturn(ZONE);
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "요약 조직"));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        customer = customerRepository.save(Customer.create(organization, "C001", "테스트 출고처", null));
        login(organization.getId(), "ROLE_OUTBOUND_STAFF");
    }

    // ---------- 상태별 건수 ----------

    @Test
    void 상태별_건수를_돌려준다() throws Exception {
        order(OutboundStatus.REQUESTED, TODAY);
        order(OutboundStatus.REQUESTED, TODAY.plusDays(3));
        order(OutboundStatus.PICKING, TODAY);
        order(OutboundStatus.SHIPPED, TODAY.minusDays(3));

        summary()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.statusCounts.REQUESTED").value(2))
                .andExpect(jsonPath("$.data.statusCounts.PICKING").value(1))
                .andExpect(jsonPath("$.data.statusCounts.SHIPPED").value(1));
    }

    @Test
    void 한_건도_없는_상태는_0으로_나온다() throws Exception {
        order(OutboundStatus.REQUESTED, TODAY);

        summary()
                .andExpect(jsonPath("$.data.statusCounts.length()").value(OutboundStatus.values().length))
                .andExpect(jsonPath("$.data.statusCounts.WAITING_STOCK").value(0))
                .andExpect(jsonPath("$.data.statusCounts.CANCELLED").value(0));
    }

    @Test
    void 출고_요청이_없으면_전부_0이다() throws Exception {
        ResultActions result = summary()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.todayScheduled").value(0));
        for (OutboundStatus status : OutboundStatus.values()) {
            result.andExpect(jsonPath("$.data.statusCounts." + status).value(0));
        }
    }

    // ---------- 오늘 출고 예정 ----------

    @Test
    void 오늘_0시는_포함하고_어제와_내일_0시는_제외한다() throws Exception {
        order(OutboundStatus.REQUESTED, TODAY.minusSeconds(1));
        order(OutboundStatus.REQUESTED, TODAY);
        order(OutboundStatus.REQUESTED, TODAY.plusDays(1).minusSeconds(1));
        order(OutboundStatus.REQUESTED, TODAY.plusDays(1));

        summary().andExpect(jsonPath("$.data.todayScheduled").value(2));
    }

    @Test
    void 오늘_요청_중_출고_완료와_취소만_예정에서_제외한다() throws Exception {
        Map<OutboundStatus, Boolean> scheduled = Map.of(
                OutboundStatus.REQUESTED, true,
                OutboundStatus.WAITING_STOCK, true,
                OutboundStatus.ALLOCATED, true,
                OutboundStatus.PICKING, true,
                OutboundStatus.INSPECTING, true,
                OutboundStatus.SHIPPED, false,
                OutboundStatus.CANCELLED, false);
        scheduled.keySet().forEach(status -> order(status, TODAY.plusHours(10)));

        summary().andExpect(jsonPath("$.data.todayScheduled").value(5));
    }

    // ---------- 권한·조직 ----------

    @Test
    void 다른_조직의_출고_요청은_세지_않는다() throws Exception {
        order(OutboundStatus.REQUESTED, TODAY);
        Organization other = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));
        login(other.getId(), "ROLE_OUTBOUND_STAFF");

        summary()
                .andExpect(jsonPath("$.data.statusCounts.REQUESTED").value(0))
                .andExpect(jsonPath("$.data.todayScheduled").value(0));
    }

    @Test
    void 출고_담당이_아니어도_조회할_수_있다() throws Exception {
        login(organization.getId(), "ROLE_INBOUND_STAFF");

        summary().andExpect(status().isOk());
    }

    @Test
    void 로그인하지_않으면_401이다() throws Exception {
        TestSecurityContextHolder.clearContext();

        summary().andExpect(status().isUnauthorized());
    }

    // ---------- 준비 ----------

    private void order(OutboundStatus status, LocalDateTime requestedDate) {
        OutboundOrder order = OutboundOrder.create(organization, customer, requestedDate);
        order.addLine(product, 10);
        ReflectionTestUtils.setField(order, "status", status);
        outboundOrderRepository.save(order);
    }

    private void login(Long organizationId, String role) {
        JwtPrincipal principal = new JwtPrincipal(1L, organizationId, "summary-tester",
                List.of(new SimpleGrantedAuthority(role)));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    private ResultActions summary() throws Exception {
        return mockMvc.perform(get("/api/outbound-orders/summary"));
    }
}
