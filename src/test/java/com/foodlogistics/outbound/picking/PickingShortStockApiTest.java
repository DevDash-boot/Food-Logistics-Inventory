package com.foodlogistics.outbound.picking;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.stocktake.Stocktake;
import com.foodlogistics.inventory.domain.stocktake.StocktakeLine;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.outbound.allocation.Allocation;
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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 덜 담은 뒤 실사하지 않은 재고 조회(GET /api/picking-tasks/short-stocks)를 실제 재고로 확인한다.
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PickingShortStockApiTest {

    private static final String URL = "/api/picking-tasks/short-stocks";
    // 실사 시작 시각은 현재 시각으로 고정되므로 피킹 완료 시각을 앞뒤로 옮겨 비교한다
    private static final LocalDateTime YESTERDAY = LocalDateTime.now().minusDays(1);

    // 구독 접근 정책은 별도 테스트에서 확인한다
    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    EntityManager em;

    private Organization organization;
    private Warehouse warehouse;
    private InventoryBalance balance;

    @BeforeEach
    void setUp() {
        organization = save(new Organization("덜 담은 재고 " + UUID.randomUUID()));
        warehouse = save(Warehouse.builder().organization(organization).code("W").name("냉장 창고").build());
        balance = stock(organization, warehouse, "LOT-1");
        login("ROLE_OUTBOUND_STAFF");
    }

    @Test
    void 덜_담은_재고를_위치와_사유와_함께_한_줄로_합친다() throws Exception {
        shortPick(organization, balance, 10, 7, "파손", YESTERDAY.minusHours(1));
        shortPick(organization, balance, 10, 8, "분실", YESTERDAY);

        request().andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].inventoryBalanceId").value(balance.getId()))
                .andExpect(jsonPath("$.data[0].productName").value("우유"))
                .andExpect(jsonPath("$.data[0].lotNumber").value("LOT-1"))
                .andExpect(jsonPath("$.data[0].warehouseName").value("냉장 창고"))
                .andExpect(jsonPath("$.data[0].locationCode").value("LOC-LOT-1"))
                .andExpect(jsonPath("$.data[0].availableQuantity").value(100))
                .andExpect(jsonPath("$.data[0].shortQuantity").value(5))
                .andExpect(jsonPath("$.data[0].reasons[0]").value("분실"))
                .andExpect(jsonPath("$.data[0].reasons[1]").value("파손"))
                .andExpect(jsonPath("$.data[0].lastPickedAt").isNotEmpty());
    }

    @Test
    void 전량_담은_재고는_나오지_않는다() throws Exception {
        shortPick(organization, balance, 10, 10, null, YESTERDAY);

        request().andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void 피킹_뒤에_시작한_실사를_완료하면_빠진다() throws Exception {
        shortPick(organization, balance, 10, 7, "파손", YESTERDAY);
        Stocktake stocktake = stocktake();
        // 진행 중인 실사는 아직 확인한 것이 아니다
        request().andExpect(jsonPath("$.data.length()").value(1));

        stocktake.complete(LocalDateTime.now());

        request().andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void 완료한_실사를_취소하면_다시_나온다() throws Exception {
        shortPick(organization, balance, 10, 7, "파손", YESTERDAY);
        Stocktake stocktake = stocktake();
        stocktake.complete(LocalDateTime.now());
        stocktake.cancel();

        request().andExpect(jsonPath("$.data.length()").value(1));
    }

    @Test
    void 피킹_전에_시작한_실사로는_빠지지_않는다() throws Exception {
        stocktake().complete(LocalDateTime.now());
        shortPick(organization, balance, 10, 7, "파손", LocalDateTime.now().plusHours(1));

        request().andExpect(jsonPath("$.data.length()").value(1));
    }

    @Test
    void 남은_수량이_없는_재고는_나오지_않는다() throws Exception {
        shortPick(organization, balance, 10, 7, "파손", YESTERDAY);
        balance.decreaseAvailable(100);

        request().andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void 다른_조직의_재고는_나오지_않는다() throws Exception {
        Organization other = save(new Organization("다른 조직 " + UUID.randomUUID()));
        Warehouse otherWarehouse = save(Warehouse.builder().organization(other).code("W").name("다른 창고").build());
        shortPick(other, stock(other, otherWarehouse, "LOT-X"), 10, 7, "파손", YESTERDAY);

        request().andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void 재고_담당자와_관리자는_조회하고_입고_담당자는_403이다() throws Exception {
        login("ROLE_INVENTORY_STAFF");
        request().andExpect(status().isOk());
        login("ROLE_ORG_ADMIN");
        request().andExpect(status().isOk());
        login("ROLE_INBOUND_STAFF");
        request().andExpect(status().isForbidden());
    }

    // ---------- 준비 ----------

    private ResultActions request() throws Exception {
        em.flush();
        return mockMvc.perform(get(URL));
    }

    private InventoryBalance stock(Organization owner, Warehouse place, String lotNumber) {
        Product product = save(Product.builder().organization(owner).sku("SKU-" + lotNumber).name("우유")
                .storageType(StorageType.CHILLED).build());
        InventoryLot lot = save(new InventoryLot(product, lotNumber, LocalDate.now(), LocalDate.now().plusDays(30)));
        StorageLocation location = save(StorageLocation.builder().warehouse(place).code("LOC-" + lotNumber)
                .storageType(StorageType.CHILLED).capacity(1000).build());
        InventoryBalance created = InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build();
        created.increaseAvailable(100);
        return save(created);
    }

    private void shortPick(Organization owner, InventoryBalance target, int allocated, int picked, String reason,
                           LocalDateTime completedAt) {
        Customer customer = save(Customer.create(owner, UUID.randomUUID().toString(), "출고처", null));
        OutboundOrder order = OutboundOrder.create(owner, customer, LocalDateTime.now().plusDays(7));
        order.addLine(target.getInventoryLot().getProduct(), allocated);
        save(order);
        Allocation allocation = save(Allocation.create(order, order.getLines().getFirst(), target,
                target.getInventoryLot(), allocated));
        PickingTask task = PickingTask.create(order);
        task.addLine(allocation);
        ReflectionTestUtils.setField(task, "status", PickingStatus.COMPLETED);
        ReflectionTestUtils.setField(task, "completedAt", completedAt);
        save(task);
        task.getLines().getFirst().pick(picked, reason);
    }

    private Stocktake stocktake() {
        Stocktake stocktake = save(Stocktake.builder().warehouse(warehouse)
                .startedAt(LocalDateTime.now()).build());
        save(StocktakeLine.builder().stocktake(stocktake).inventoryBalance(balance).build());
        return stocktake;
    }

    private <T> T save(T entity) {
        em.persist(entity);
        return entity;
    }

    private void login(String role) {
        JwtPrincipal principal = new JwtPrincipal(1L, organization.getId(), "short-stock-tester",
                List.of(new SimpleGrantedAuthority(role)));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }
}
