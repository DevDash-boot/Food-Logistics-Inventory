package com.foodlogistics.dashboard;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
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

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 메인 화면과 대시보드가 쓰는 재고 합계
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class StockSummaryApiTest {

    private static final String PATH = "/api/dashboard/stock-summary";

    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    @Autowired MockMvc mockMvc;
    @Autowired EntityManager em;
    @Autowired Clock clock;

    private Organization organization;
    private StorageLocation location;
    private Product product;
    private LocalDate today;

    @BeforeEach
    void setUp() {
        today = LocalDate.now(clock);
        organization = newOrganization("재고 요약");
        login(organization);
    }

    @Test
    void 만료_LOT는_가용에_넣지_않고_따로_센다() throws Exception {
        InventoryBalance fresh = balance("오늘까지", today);
        fresh.increaseAvailable(10);
        fresh.allocate(3);
        fresh.increaseQuarantined(2);
        balance("어제까지", today.minusDays(1)).increaseAvailable(5);
        // 만료됐지만 남은 수량이 없는 행
        balance("모두 나감", today.minusDays(1));

        mockMvc.perform(get(PATH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(17))
                .andExpect(jsonPath("$.data.available").value(7))
                .andExpect(jsonPath("$.data.allocated").value(3))
                .andExpect(jsonPath("$.data.quarantined").value(2))
                .andExpect(jsonPath("$.data.expired").value(5))
                .andExpect(jsonPath("$.data.expiredRows").value(1));
    }

    @Test
    void 다른_조직의_재고는_세지_않고_재고가_없으면_0이다() throws Exception {
        balance("우리 재고", today).increaseAvailable(10);
        login(newOrganization("다른 조직"));

        mockMvc.perform(get(PATH))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.expiredRows").value(0));
    }

    @Test
    void 로그인하지_않으면_401이다() throws Exception {
        TestSecurityContextHolder.clearContext();

        mockMvc.perform(get(PATH)).andExpect(status().isUnauthorized());
    }

    private Organization newOrganization(String name) {
        Organization saved = save(new Organization(name));
        Warehouse warehouse = save(Warehouse.builder().organization(saved).code("W").name("창고").build());
        location = save(StorageLocation.builder().warehouse(warehouse).code("A-01")
                .storageType(StorageType.CHILLED).capacity(1000).build());
        product = save(Product.builder().organization(saved).sku("P").name("상품")
                .storageType(StorageType.CHILLED).build());
        return saved;
    }

    private InventoryBalance balance(String lotNumber, LocalDate expirationDate) {
        InventoryLot lot = save(new InventoryLot(product, lotNumber, expirationDate.minusMonths(1), expirationDate));
        return save(InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build());
    }

    private void login(Organization target) {
        JwtPrincipal principal = new JwtPrincipal(1L, target.getId(), "stock-summary-tester",
                List.of(new SimpleGrantedAuthority("ROLE_INBOUND_STAFF")));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    private <T> T save(T entity) {
        em.persist(entity);
        return entity;
    }
}
