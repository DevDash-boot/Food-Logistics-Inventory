package com.foodlogistics.outbound.allocation;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.common.DisableForeignKeys;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 재고 일부만 잡은 채 오래 기다리는 출고 요청 조회(GET /api/outbound-orders/partial-allocations)를 확인한다.
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@DisableForeignKeys
class PartialAllocationApiTest {

    private static final String URL = "/api/outbound-orders/partial-allocations";

    // 구독 접근 정책은 별도 테스트에서 확인한다
    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    EntityManager em;

    private Organization organization;

    @BeforeEach
    void setUp() {
        organization = save(new Organization("부분 할당 " + UUID.randomUUID()));
        login("ROLE_OUTBOUND_STAFF");
    }

    @Test
    void 하루_넘게_재고_일부만_잡고_있는_요청을_오래된_순으로_준다() throws Exception {
        Long newer = order(organization, false, LocalDateTime.now(ZoneId.of("Asia/Seoul")).minusDays(2), 3);
        // DB가 시각을 마이크로초로 반올림하므로 정확히 3일 전으로 잡으면 경과 시간이 1분 모자랄 수 있다
        Long older = order(organization, false, LocalDateTime.now(ZoneId.of("Asia/Seoul")).minusDays(3).minusSeconds(30), 4, 6);

        mockMvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].outboundOrderId").value(older))
                .andExpect(jsonPath("$.data[0].customerName").value("출고처"))
                .andExpect(jsonPath("$.data[0].requestedDate").isNotEmpty())
                .andExpect(jsonPath("$.data[0].allocatedQuantity").value(10))
                .andExpect(jsonPath("$.data[0].allocatedAt").isNotEmpty())
                .andExpect(jsonPath("$.data[0].elapsedMinutes").value(3 * 24 * 60))
                .andExpect(jsonPath("$.data[1].outboundOrderId").value(newer));
    }

    @Test
    void 기준_시간이_지나지_않은_요청은_빠지고_기준을_줄이면_나온다() throws Exception {
        order(organization, false, LocalDateTime.now(ZoneId.of("Asia/Seoul")).minusHours(2), 3);

        mockMvc.perform(get(URL)).andExpect(jsonPath("$.data.length()").value(0));
        mockMvc.perform(get(URL).param("minutes", "60")).andExpect(jsonPath("$.data.length()").value(1));
    }

    @Test
    void 전부_할당된_요청과_재고를_잡지_않은_요청은_나오지_않는다() throws Exception {
        order(organization, true, LocalDateTime.now(ZoneId.of("Asia/Seoul")).minusDays(2), 3);
        order(organization, false, LocalDateTime.now(ZoneId.of("Asia/Seoul")).minusDays(2));

        mockMvc.perform(get(URL)).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void 해제한_할당은_세지_않는다() throws Exception {
        Long id = order(organization, false, LocalDateTime.now(ZoneId.of("Asia/Seoul")).minusDays(2), 3);
        em.createQuery("update Allocation a set a.allocationStatus = :status where a.outboundOrder.id = :id")
                .setParameter("status", AllocationStatus.RELEASED).setParameter("id", id).executeUpdate();

        mockMvc.perform(get(URL)).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void 다른_조직의_요청은_나오지_않는다() throws Exception {
        order(save(new Organization("다른 조직 " + UUID.randomUUID())), false, LocalDateTime.now(ZoneId.of("Asia/Seoul")).minusDays(2), 3);

        mockMvc.perform(get(URL)).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void 기준이_1분보다_작으면_400이다() throws Exception {
        mockMvc.perform(get(URL).param("minutes", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 출고_담당이_아니면_403이다() throws Exception {
        login("ROLE_INVENTORY_STAFF");
        mockMvc.perform(get(URL)).andExpect(status().isForbidden());
    }

    // ---------- 준비 ----------

    private Long order(Organization owner, boolean fullyAllocated, LocalDateTime allocatedAt, int... quantities) {
        Product product = save(Product.builder().organization(owner).sku(UUID.randomUUID().toString()).name("우유")
                .storageType(StorageType.CHILLED).build());
        Customer customer = save(Customer.create(owner, UUID.randomUUID().toString(), "출고처", null));
        OutboundOrder order = OutboundOrder.create(owner, customer, LocalDateTime.now().plusDays(7));
        order.addLine(product, 100);
        order.applyAllocationResult(fullyAllocated);
        save(order);
        for (int quantity : quantities) {
            save(AllocationFixture.create(em, order, order.getLines().getFirst(), quantity));
        }
        em.flush();
        // 할당 시각은 저장할 때 자동으로 채워지므로 과거로 옮긴다
        em.createNativeQuery("update allocation_tb set created_at = :at where outbound_order_id = :id")
                .setParameter("at", allocatedAt).setParameter("id", order.getId()).executeUpdate();
        return order.getId();
    }

    private <T> T save(T entity) {
        em.persist(entity);
        return entity;
    }

    private void login(String role) {
        JwtPrincipal principal = new JwtPrincipal(1L, organization.getId(), "partial-allocation-tester",
                List.of(new SimpleGrantedAuthority(role)));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }
}
