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

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 출고 요청 목록의 납기 조건(dueFilter)을 HTTP 수준에서 확인한다. (#8)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OutboundOrderDueFilterApiTest {

    private static final String BASE = "/api/outbound-orders";
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
    // 자정 근처에 돌려도 결과가 같도록 현재 시각을 고정한다
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 17, 15, 0);
    private static final LocalDateTime TODAY = NOW.toLocalDate().atStartOfDay();

    @MockitoBean(name = "businessClock")
    Clock outboundClock;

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

    private Organization organization;
    private Customer customer;
    private Product product;

    @BeforeEach
    void setUp() {
        when(outboundClock.instant()).thenReturn(NOW.atZone(ZONE).toInstant());
        when(outboundClock.getZone()).thenReturn(ZONE);
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "납기 조건 조직"));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        customer = customerRepository.save(Customer.create(organization, "C001", "테스트 출고처", null));
        login(organization.getId());
    }

    @Test
    void OVERDUE는_오늘_이전의_진행_중_요청만_나온다() throws Exception {
        Long yesterday = order(OutboundStatus.REQUESTED, TODAY.minusDays(1));
        Long old = order(OutboundStatus.WAITING_STOCK, TODAY.minusDays(3));
        order(OutboundStatus.REQUESTED, TODAY);
        order(OutboundStatus.REQUESTED, TODAY.plusDays(1));
        // 출고 완료와 취소는 납기가 지나도 초과가 아니다
        order(OutboundStatus.SHIPPED, TODAY.minusDays(1));
        order(OutboundStatus.CANCELLED, TODAY.minusDays(1));

        list("OVERDUE")
                .andExpect(status().isOk())
                // 총 건수도 같은 조건으로 센다
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.content[?(@.id == " + yesterday + ")]").exists())
                .andExpect(jsonPath("$.data.content[?(@.id == " + old + ")]").exists());
    }

    @Test
    void TODAY는_오늘_0시부터_23시59분까지의_진행_중_요청만_나온다() throws Exception {
        Long start = order(OutboundStatus.REQUESTED, TODAY);
        Long end = order(OutboundStatus.PICKING, TODAY.plusHours(23).plusMinutes(59));
        order(OutboundStatus.REQUESTED, TODAY.minusSeconds(1));
        order(OutboundStatus.REQUESTED, TODAY.plusDays(1));
        order(OutboundStatus.SHIPPED, TODAY);

        list("TODAY")
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.content[?(@.id == " + start + ")]").exists())
                .andExpect(jsonPath("$.data.content[?(@.id == " + end + ")]").exists());
    }

    @Test
    void SOON은_내일부터_3일_안의_진행_중_요청만_나온다() throws Exception {
        Long tomorrow = order(OutboundStatus.REQUESTED, TODAY.plusDays(1));
        Long third = order(OutboundStatus.ALLOCATED, TODAY.plusDays(3).plusHours(23));
        // 오늘, 4일 뒤 0시는 범위 밖이다
        order(OutboundStatus.REQUESTED, TODAY.plusHours(23));
        order(OutboundStatus.REQUESTED, TODAY.plusDays(4));
        order(OutboundStatus.CANCELLED, TODAY.plusDays(2));

        list("SOON")
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.content[?(@.id == " + tomorrow + ")]").exists())
                .andExpect(jsonPath("$.data.content[?(@.id == " + third + ")]").exists());
    }

    @Test
    void 납기_조건을_생략하면_상태와_날짜에_상관없이_전체가_나온다() throws Exception {
        order(OutboundStatus.REQUESTED, TODAY.minusDays(1));
        order(OutboundStatus.SHIPPED, TODAY.minusDays(1));
        order(OutboundStatus.CANCELLED, TODAY.plusDays(10));

        mockMvc.perform(get(BASE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(3));
    }

    @Test
    void 납기_조건과_날짜_범위는_겹치는_구간만_남는다() throws Exception {
        order(OutboundStatus.REQUESTED, TODAY.minusDays(3));
        Long recent = order(OutboundStatus.REQUESTED, TODAY.minusDays(1));

        // 초과 조건 안에서 2일 전부터만 본다
        mockMvc.perform(get(BASE).param("dueFilter", "OVERDUE").param("from", TODAY.minusDays(2).toLocalDate().toString()))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(recent));
        // 겹치는 구간이 없으면 빈 목록이다
        mockMvc.perform(get(BASE).param("dueFilter", "TODAY").param("to", TODAY.minusDays(1).toLocalDate().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void 납기_조건은_상태_우선순위_조건과_함께_쓸_수_있다() throws Exception {
        Long highWaiting = order(OutboundStatus.WAITING_STOCK, TODAY.minusDays(1), OutboundPriority.HIGH);
        order(OutboundStatus.REQUESTED, TODAY.minusDays(1), OutboundPriority.HIGH);
        order(OutboundStatus.WAITING_STOCK, TODAY.minusDays(1), OutboundPriority.NORMAL);

        mockMvc.perform(get(BASE).param("dueFilter", "OVERDUE").param("status", "WAITING_STOCK")
                        .param("priority", "HIGH"))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(highWaiting));
    }

    @Test
    void 납기_조건은_우선순위_정렬과_페이징에서도_같다() throws Exception {
        Long low = order(OutboundStatus.REQUESTED, TODAY.minusDays(1), OutboundPriority.LOW);
        Long high = order(OutboundStatus.REQUESTED, TODAY.minusDays(2), OutboundPriority.HIGH);
        order(OutboundStatus.SHIPPED, TODAY.minusDays(1), OutboundPriority.HIGH);

        mockMvc.perform(get(BASE).param("dueFilter", "OVERDUE").param("sort", "priority,asc")
                        .param("page", "0").param("size", "1"))
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(high));
        mockMvc.perform(get(BASE).param("dueFilter", "OVERDUE").param("sort", "priority,asc")
                        .param("page", "1").param("size", "1"))
                .andExpect(jsonPath("$.data.content[0].id").value(low));
    }

    @Test
    void 다른_조직의_요청은_나오지_않는다() throws Exception {
        Organization other = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));
        Customer otherCustomer = customerRepository.save(Customer.create(other, "C001", "다른 출고처", null));
        OutboundOrder otherOrder = OutboundOrder.create(other, otherCustomer, TODAY.minusDays(1));
        otherOrder.addLine(product, 10);
        outboundOrderRepository.save(otherOrder);
        order(OutboundStatus.REQUESTED, TODAY.minusDays(1));

        list("OVERDUE").andExpect(jsonPath("$.data.totalElements").value(1));
    }

    @Test
    void openOnly는_출고_완료와_취소를_뺀다() throws Exception {
        order(OutboundStatus.REQUESTED, TODAY, OutboundPriority.HIGH);
        order(OutboundStatus.ALLOCATED, TODAY, OutboundPriority.HIGH);
        order(OutboundStatus.SHIPPED, TODAY, OutboundPriority.HIGH);
        order(OutboundStatus.CANCELLED, TODAY, OutboundPriority.HIGH);

        mockMvc.perform(get(BASE).param("openOnly", "true").param("priority", "HIGH"))
                .andExpect(jsonPath("$.data.totalElements").value(2));
    }

    @Test
    void pickedOn은_그날_피킹을_완료한_요청만_나온다() throws Exception {
        Long today = order(OutboundStatus.INSPECTING, TODAY);
        completePicking(today, TODAY.plusHours(9));
        completePicking(order(OutboundStatus.SHIPPED, TODAY), TODAY.minusSeconds(1));
        order(OutboundStatus.INSPECTING, TODAY);

        mockMvc.perform(get(BASE).param("pickedOn", TODAY.toLocalDate().toString()))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(today));
    }

    @Test
    void 없는_납기_조건_값은_400이다() throws Exception {
        list("LATE")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    private void completePicking(Long orderId, LocalDateTime completedAt) {
        PickingTask task = PickingTask.create(outboundOrderRepository.findById(orderId).orElseThrow());
        ReflectionTestUtils.setField(task, "status", PickingStatus.COMPLETED);
        ReflectionTestUtils.setField(task, "completedAt", completedAt);
        pickingRepository.save(task);
    }

    private ResultActions list(String dueFilter) throws Exception {
        return mockMvc.perform(get(BASE).param("dueFilter", dueFilter));
    }

    private Long order(OutboundStatus status, LocalDateTime requestedDate) {
        return order(status, requestedDate, OutboundPriority.NORMAL);
    }

    private Long order(OutboundStatus status, LocalDateTime requestedDate, OutboundPriority priority) {
        OutboundOrder order = OutboundOrder.create(organization, customer, requestedDate);
        order.addLine(product, 10);
        order.changePriority(priority);
        ReflectionTestUtils.setField(order, "status", status);
        return outboundOrderRepository.save(order).getId();
    }

    private void login(Long organizationId) {
        JwtPrincipal principal = new JwtPrincipal(1L, organizationId, "due-tester",
                List.of(new SimpleGrantedAuthority("ROLE_OUTBOUND_STAFF")));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }
}
