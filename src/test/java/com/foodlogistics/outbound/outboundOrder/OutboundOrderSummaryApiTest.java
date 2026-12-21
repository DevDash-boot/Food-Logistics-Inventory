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
import com.foodlogistics.outbound.picking.PickingRepository;
import com.foodlogistics.outbound.picking.PickingStatus;
import com.foodlogistics.outbound.picking.PickingTask;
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
    @Autowired
    PickingRepository pickingRepository;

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

    // ---------- 긴급 대기 건수 ----------

    @Test
    void 긴급_대기_건수는_출고_완료와_취소를_뺀_상_우선순위_요청이다() throws Exception {
        order(OutboundStatus.REQUESTED, OutboundPriority.HIGH, TODAY);
        order(OutboundStatus.WAITING_STOCK, OutboundPriority.HIGH, TODAY);
        order(OutboundStatus.PICKING, OutboundPriority.HIGH, TODAY);
        order(OutboundStatus.SHIPPED, OutboundPriority.HIGH, TODAY);
        order(OutboundStatus.CANCELLED, OutboundPriority.HIGH, TODAY);
        // 중·하 우선순위는 세지 않는다
        order(OutboundStatus.REQUESTED, OutboundPriority.NORMAL, TODAY);
        order(OutboundStatus.REQUESTED, OutboundPriority.LOW, TODAY);

        summary().andExpect(jsonPath("$.data.urgentPending").value(3));
    }

    @Test
    void 긴급_대기_건수는_출고일과_상관없이_센다() throws Exception {
        order(OutboundStatus.REQUESTED, OutboundPriority.HIGH, TODAY.minusDays(5));
        order(OutboundStatus.ALLOCATED, OutboundPriority.HIGH, TODAY.plusDays(10));

        summary()
                .andExpect(jsonPath("$.data.urgentPending").value(2))
                // 오늘 출고 예정에는 들어가지 않는다
                .andExpect(jsonPath("$.data.todayScheduled").value(0));
    }

    @Test
    void 다른_조직의_긴급_요청은_세지_않는다() throws Exception {
        Organization other = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));
        Customer otherCustomer = customerRepository.save(Customer.create(other, "C001", "다른 출고처", null));
        order(other, otherCustomer, OutboundStatus.REQUESTED, OutboundPriority.HIGH, TODAY);
        order(OutboundStatus.REQUESTED, OutboundPriority.HIGH, TODAY);

        summary().andExpect(jsonPath("$.data.urgentPending").value(1));
    }

    // ---------- 오늘 완료한 피킹 ----------

    @Test
    void 오늘_완료한_피킹만_센다_0시는_포함하고_어제와_내일_0시는_제외한다() throws Exception {
        pickingTask(order(OutboundStatus.INSPECTING, TODAY), PickingStatus.COMPLETED, TODAY.minusSeconds(1));
        pickingTask(order(OutboundStatus.INSPECTING, TODAY), PickingStatus.COMPLETED, TODAY);
        pickingTask(order(OutboundStatus.INSPECTING, TODAY), PickingStatus.COMPLETED, TODAY.plusDays(1).minusSeconds(1));
        pickingTask(order(OutboundStatus.INSPECTING, TODAY), PickingStatus.COMPLETED, TODAY.plusDays(1));

        summary().andExpect(jsonPath("$.data.todayPickingCompleted").value(2));
    }

    @Test
    void 완료하지_않았거나_시각이_없는_피킹은_세지_않는다() throws Exception {
        pickingTask(order(OutboundStatus.ALLOCATED, TODAY), PickingStatus.PENDING, null);
        pickingTask(order(OutboundStatus.PICKING, TODAY), PickingStatus.IN_PROGRESS, null);
        // 시각 기록 전에 완료된 기존 작업
        pickingTask(order(OutboundStatus.INSPECTING, TODAY), PickingStatus.COMPLETED, null);
        pickingTask(order(OutboundStatus.INSPECTING, TODAY), PickingStatus.COMPLETED, TODAY.plusHours(9));

        summary().andExpect(jsonPath("$.data.todayPickingCompleted").value(1));
    }

    @Test
    void 다른_조직의_피킹은_세지_않는다() throws Exception {
        Organization other = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));
        Customer otherCustomer = customerRepository.save(Customer.create(other, "C001", "다른 출고처", null));
        pickingTask(order(other, otherCustomer, OutboundStatus.INSPECTING, OutboundPriority.NORMAL, TODAY),
                PickingStatus.COMPLETED, TODAY.plusHours(9));
        pickingTask(order(OutboundStatus.INSPECTING, TODAY), PickingStatus.COMPLETED, TODAY.plusHours(9));

        summary().andExpect(jsonPath("$.data.todayPickingCompleted").value(1));
    }

    @Test
    void 요청이_없으면_긴급_대기와_오늘_완료_피킹도_0이다() throws Exception {
        summary()
                .andExpect(jsonPath("$.data.urgentPending").value(0))
                .andExpect(jsonPath("$.data.todayPickingCompleted").value(0));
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

    // ---------- 납기 초과 ----------

    @Test
    void 납기_초과는_오늘_0시_이전의_진행_중_요청만_센다() throws Exception {
        order(OutboundStatus.REQUESTED, TODAY.minusSeconds(1));
        order(OutboundStatus.PICKING, TODAY.minusDays(5));
        // 오늘 0시부터는 초과가 아니다
        order(OutboundStatus.REQUESTED, TODAY);
        order(OutboundStatus.REQUESTED, TODAY.plusDays(1));
        // 출고 완료와 취소는 지난 요청이어도 세지 않는다
        order(OutboundStatus.SHIPPED, TODAY.minusDays(1));
        order(OutboundStatus.CANCELLED, TODAY.minusDays(1));

        summary().andExpect(jsonPath("$.data.overdue").value(2));
    }

    @Test
    void 납기_초과_건수는_목록의_OVERDUE_조건과_같다() throws Exception {
        order(OutboundStatus.WAITING_STOCK, TODAY.minusDays(2));
        order(OutboundStatus.REQUESTED, TODAY.minusDays(1));
        order(OutboundStatus.SHIPPED, TODAY.minusDays(1));

        summary().andExpect(jsonPath("$.data.overdue").value(2));
        mockMvc.perform(get("/api/outbound-orders").param("dueFilter", "OVERDUE"))
                .andExpect(jsonPath("$.data.totalElements").value(2));
    }

    @Test
    void 요청이_없으면_납기_초과도_0이다() throws Exception {
        summary().andExpect(jsonPath("$.data.overdue").value(0));
    }

    @Test
    void 다른_조직의_납기_초과_요청은_세지_않는다() throws Exception {
        Organization other = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));
        Customer otherCustomer = customerRepository.save(Customer.create(other, "C001", "다른 출고처", null));
        order(other, otherCustomer, OutboundStatus.REQUESTED, OutboundPriority.NORMAL, TODAY.minusDays(1));
        order(OutboundStatus.REQUESTED, TODAY.minusDays(1));

        summary().andExpect(jsonPath("$.data.overdue").value(1));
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

    private OutboundOrder order(OutboundStatus status, LocalDateTime requestedDate) {
        return order(organization, customer, status, OutboundPriority.NORMAL, requestedDate);
    }

    private OutboundOrder order(OutboundStatus status, OutboundPriority priority, LocalDateTime requestedDate) {
        return order(organization, customer, status, priority, requestedDate);
    }

    private OutboundOrder order(Organization org, Customer orderCustomer, OutboundStatus status,
                                OutboundPriority priority, LocalDateTime requestedDate) {
        OutboundOrder order = OutboundOrder.create(org, orderCustomer, requestedDate);
        order.addLine(product, 10);
        order.changePriority(priority);
        ReflectionTestUtils.setField(order, "status", status);
        return outboundOrderRepository.save(order);
    }

    // 피킹 작업을 만들고 상태와 완료 시각을 정한다 (시각 기록은 엔터티 메서드로만 되어 직접 지정한다)
    private void pickingTask(OutboundOrder order, PickingStatus status, LocalDateTime completedAt) {
        PickingTask task = PickingTask.create(order);
        ReflectionTestUtils.setField(task, "status", status);
        ReflectionTestUtils.setField(task, "completedAt", completedAt);
        pickingRepository.save(task);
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
