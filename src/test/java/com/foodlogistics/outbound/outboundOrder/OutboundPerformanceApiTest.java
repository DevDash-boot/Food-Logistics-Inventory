package com.foodlogistics.outbound.outboundOrder;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.outbound.allocation.AllocationService;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.picking.PickingRepository;
import com.foodlogistics.outbound.picking.PickingReq;
import com.foodlogistics.outbound.picking.PickingRes;
import com.foodlogistics.outbound.picking.PickingService;
import com.foodlogistics.outbound.shipment.ShipmentService;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionReq;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionResult;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionService;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 기간별 출고 실적 집계를 실제 확정 흐름으로 확인한다. (#10)
// 매번 새 조직을 만들어 쓰므로 데이터를 지우지 않는다.
@SpringBootTest
@AutoConfigureMockMvc
class OutboundPerformanceApiTest {

    // 구독 접근 정책은 별도 테스트에서 확인한다.
    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    @Autowired MockMvc mockMvc;
    @Autowired Clock outboundClock;
    @Autowired ShipmentService shipmentService;
    @Autowired AllocationService allocationService;
    @Autowired PickingService pickingService;
    @Autowired PickingRepository pickingRepository;
    @Autowired ShippingInspectionService inspectionService;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;

    private long orgId;
    private long userId;
    private long firstCustomerId;
    private long secondCustomerId;
    private Organization organization;
    private Product product;
    private LocalDate today;

    @BeforeEach
    void setUp() {
        today = LocalDate.now(outboundClock);
        tx.executeWithoutResult(status -> {
            String suffix = UUID.randomUUID().toString();
            organization = save(new Organization("Performance " + suffix));
            User user = save(new User(null, suffix + "-u", "unused-test-hash", "Tester", organization, UserStatus.ACTIVE));
            Warehouse warehouse = save(Warehouse.builder().organization(organization).code("W").name("Test").build());
            StorageLocation location = save(StorageLocation.builder().warehouse(warehouse).code("LOC")
                    .storageType(StorageType.CHILLED).capacity(100000).build());
            product = save(Product.builder().organization(organization).sku("P").name("P")
                    .storageType(StorageType.CHILLED).build());
            InventoryLot lot = save(new InventoryLot(product, "L", today.minusMonths(1), today.plusYears(5)));
            InventoryBalance balance = InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build();
            balance.increaseAvailable(100);
            location.increaseUsedCapacity(100);
            save(balance);
            firstCustomerId = save(Customer.create(organization, "C1", "가나마트", null)).getId();
            secondCustomerId = save(Customer.create(organization, "C2", "다라마트", null)).getId();
            orgId = organization.getId();
            userId = user.getId();
        });

        // 가나마트 1건 3개, 다라마트 2건 5개와 4개(하나는 어제 확정), 확정 전 1건
        ship(firstCustomerId, 3, 3);
        ship(secondCustomerId, 5, 5);
        long yesterdayOrder = ship(secondCustomerId, 6, 4);
        newOrder(firstCustomerId, 7);
        tx.executeWithoutResult(status -> em.createQuery(
                        "update OutboundOrder o set o.shippedAt = :at where o.id = :id")
                .setParameter("at", today.minusDays(1).atTime(23, 59))
                .setParameter("id", yesterdayOrder)
                .executeUpdate());
        login(orgId, "ROLE_OUTBOUND_STAFF");
    }

    @Test
    void 일자별로_건수와_실출고_수량을_내고_출고_없는_날은_0이다() throws Exception {
        performance(today.minusDays(2), today, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].date").value(today.minusDays(2).toString()))
                .andExpect(jsonPath("$.data[0].orderCount").value(0))
                .andExpect(jsonPath("$.data[0].quantity").value(0))
                .andExpect(jsonPath("$.data[1].orderCount").value(1))
                .andExpect(jsonPath("$.data[1].quantity").value(4))
                .andExpect(jsonPath("$.data[2].orderCount").value(2))
                .andExpect(jsonPath("$.data[2].quantity").value(8));
    }

    @Test
    void 출고처별로_수량이_많은_순서로_낸다() throws Exception {
        performance(today.minusDays(1), today, "CUSTOMER")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].customerId").value(secondCustomerId))
                .andExpect(jsonPath("$.data[0].customerName").value("다라마트"))
                .andExpect(jsonPath("$.data[0].orderCount").value(2))
                .andExpect(jsonPath("$.data[0].quantity").value(9))
                .andExpect(jsonPath("$.data[1].customerId").value(firstCustomerId))
                .andExpect(jsonPath("$.data[1].orderCount").value(1))
                .andExpect(jsonPath("$.data[1].quantity").value(3));
    }

    @Test
    void 조회_기간_밖의_출고는_세지_않는다() throws Exception {
        performance(today, today, "CUSTOMER")
                .andExpect(jsonPath("$.data[0].quantity").value(5))
                .andExpect(jsonPath("$.data[1].quantity").value(3));
    }

    @Test
    void 다른_조직의_출고는_나오지_않는다() throws Exception {
        login(Long.MAX_VALUE, "ROLE_OUTBOUND_STAFF");

        performance(today, today, "CUSTOMER")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void 조회_기간은_92일까지다() throws Exception {
        performance(today.minusDays(91), today, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(92));
        performance(today.minusDays(92), today, null).andExpect(status().isBadRequest());
    }

    @Test
    void 기간이_없거나_거꾸로이거나_묶음_기준이_틀리면_400이다() throws Exception {
        mockMvc.perform(get("/api/outbound-orders/performance").param("to", today.toString()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/outbound-orders/performance").param("from", today.toString()))
                .andExpect(status().isBadRequest());
        performance(today, today.minusDays(1), null).andExpect(status().isBadRequest());
        performance(today, today, "WEEK").andExpect(status().isBadRequest());
    }

    @Test
    void 로그인하지_않으면_401이다() throws Exception {
        TestSecurityContextHolder.clearContext();

        performance(today, today, null).andExpect(status().isUnauthorized());
    }

    private ResultActions performance(LocalDate from, LocalDate to, String groupBy) throws Exception {
        var request = get("/api/outbound-orders/performance")
                .param("from", from.toString())
                .param("to", to.toString());
        if (groupBy != null) {
            request.param("groupBy", groupBy);
        }
        return mockMvc.perform(request);
    }

    private long newOrder(long customerId, int quantity) {
        return tx.execute(status -> {
            OutboundOrder order = OutboundOrder.create(em.getReference(Organization.class, orgId),
                    em.find(Customer.class, customerId), today.plusDays(7).atTime(9, 0));
            order.addLine(em.find(Product.class, product.getId()), quantity);
            return save(order).getId();
        });
    }

    // 할당부터 확정까지, 피킹 수량은 picked
    private long ship(long customerId, int requested, int picked) {
        long orderId = newOrder(customerId, requested);
        allocationService.allocate(orgId, userId, orderId);
        Long taskId = pickingRepository.findByOutboundOrderId(orderId).orElseThrow().getId();
        List<PickingReq.LineDto> lines = pickingService.start(orgId, userId, taskId).lines().stream()
                .map((PickingRes.PickingLineDto line) -> new PickingReq.LineDto(line.id(), picked,
                        picked < line.allocatedQuantity() ? "파손" : null))
                .toList();
        pickingService.complete(orgId, userId, taskId, new PickingReq.CompleteDto(lines));
        inspectionService.inspect(orgId, userId, orderId,
                new ShippingInspectionReq.CreateDto(ShippingInspectionResult.PASSED, null, null));
        shipmentService.confirm(orgId, userId, orderId);
        return orderId;
    }

    private void login(long organizationId, String role) {
        JwtPrincipal principal = new JwtPrincipal(userId, organizationId, "performance-tester",
                List.of(new SimpleGrantedAuthority(role)));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    private <T> T save(T entity) {
        em.persist(entity);
        return entity;
    }
}
