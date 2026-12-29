package com.foodlogistics.outbound.shipment;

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
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.picking.PickingRepository;
import com.foodlogistics.outbound.picking.PickingReq;
import com.foodlogistics.outbound.picking.PickingRes;
import com.foodlogistics.outbound.picking.PickingService;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionReq;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionResult;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionService;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
import jakarta.persistence.EntityManager;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 확정한 출고 결과를 다시 조회하는 API를 실제 재고로 확인한다. (#10)
// 매번 새 조직을 만들어 쓰므로 데이터를 지우지 않는다.
@SpringBootTest
@AutoConfigureMockMvc
class ShipmentDetailApiTest {

    private static final LocalDateTime REQUESTED_AT = LocalDateTime.of(2030, 1, 10, 9, 0);
    private static final LocalDate EXPIRATION = LocalDate.of(2030, 3, 1);

    // 구독 접근 정책은 별도 테스트에서 확인한다.
    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    @Autowired MockMvc mockMvc;
    @Autowired ShipmentService shipmentService;
    @Autowired AllocationService allocationService;
    @Autowired PickingService pickingService;
    @Autowired PickingRepository pickingRepository;
    @Autowired ShippingInspectionService inspectionService;
    @Autowired EntityManager em;
    @Autowired TransactionTemplate tx;

    private long orgId;
    private long userId;
    private long orderId;
    private long locationId;

    @BeforeEach
    void setUp() {
        // 상품 2개를 7개씩 요청하고, L1은 2개 모자라게 피킹한다
        prepare(5);
    }

    // L1의 피킹 수량을 받아 검수 합격까지 진행
    private void prepare(int shortLineQuantity) {
        tx.executeWithoutResult(status -> {
            String suffix = UUID.randomUUID().toString();
            Organization org = save(new Organization("Detail " + suffix));
            User user = save(new User(null, suffix + "-u", "unused-test-hash", "Tester", org, UserStatus.ACTIVE));
            Customer customer = save(Customer.create(org, "C-" + suffix.substring(0, 8), "출고처", null));
            Warehouse warehouse = save(Warehouse.builder().organization(org).code("W").name("Test").build());
            StorageLocation location = save(StorageLocation.builder().warehouse(warehouse).code("LOC")
                    .storageType(StorageType.CHILLED).capacity(100000).build());
            OutboundOrder order = OutboundOrder.create(org, customer, REQUESTED_AT);
            for (int i = 0; i < 2; i++) {
                Product product = save(Product.builder().organization(org).sku("P" + i).name("P" + i)
                        .storageType(StorageType.CHILLED).build());
                InventoryLot lot = save(new InventoryLot(product, "L" + i, EXPIRATION.minusMonths(2), EXPIRATION));
                InventoryBalance balance = InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build();
                balance.increaseAvailable(10);
                save(balance);
                order.addLine(product, 7);
            }
            location.increaseUsedCapacity(20);
            locationId = location.getId();
            orgId = org.getId();
            userId = user.getId();
            orderId = save(order).getId();
        });

        allocationService.allocate(orgId, userId, orderId);
        Long taskId = pickingRepository.findByOutboundOrderId(orderId).orElseThrow().getId();
        List<PickingReq.LineDto> lines = pickingService.start(orgId, userId, taskId).lines().stream()
                .map((PickingRes.PickingLineDto line) -> "L1".equals(line.lotNumber())
                        ? new PickingReq.LineDto(line.id(), shortLineQuantity, "파손")
                        : new PickingReq.LineDto(line.id(), line.allocatedQuantity(), null))
                .toList();
        pickingService.complete(orgId, userId, taskId, new PickingReq.CompleteDto(lines));
        inspectionService.inspect(orgId, userId, orderId,
                new ShippingInspectionReq.CreateDto(ShippingInspectionResult.PASSED, null, null));
        login(orgId, "ROLE_OUTBOUND_STAFF");
    }

    @Test
    void 확정한_요청은_LOT별_수량과_확정_시각과_확정자가_나온다() throws Exception {
        confirm();

        shipment()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(orderId))
                .andExpect(jsonPath("$.data.status").value("SHIPPED"))
                .andExpect(jsonPath("$.data.shippedAt").exists())
                .andExpect(jsonPath("$.data.confirmedById").value(userId))
                .andExpect(jsonPath("$.data.confirmedByName").value("Tester"))
                .andExpect(jsonPath("$.data.lines.length()").value(2))
                .andExpect(jsonPath("$.data.lines[0].lotNumber").value("L0"))
                .andExpect(jsonPath("$.data.lines[0].locationCode").value("LOC"))
                .andExpect(jsonPath("$.data.lines[0].allocatedQuantity").value(7))
                .andExpect(jsonPath("$.data.lines[0].quantity").value(7))
                .andExpect(jsonPath("$.data.lines[1].lotNumber").value("L1"))
                .andExpect(jsonPath("$.data.lines[1].allocatedQuantity").value(7))
                .andExpect(jsonPath("$.data.lines[1].quantity").value(5));
    }

    @Test
    void 확정_뒤에_출고처를_고쳐도_확정할_때의_이름과_주소가_나온다() throws Exception {
        editCustomer("확정 때 출고처", "서울시 강남구 1");
        confirm();
        editCustomer("바뀐 출고처", "부산시 해운대구 2");

        shipment()
                .andExpect(jsonPath("$.data.customerName").value("확정 때 출고처"))
                .andExpect(jsonPath("$.data.customerAddress").value("서울시 강남구 1"));
    }

    @Test
    void 확정_당시_출고처가_없는_요청은_현재_출고처가_나온다() throws Exception {
        editCustomer("현재 출고처", "서울시 강남구 1");
        confirm();
        tx.executeWithoutResult(status -> em.createQuery("""
                update OutboundOrder o set o.shippedCustomerName = null, o.shippedCustomerAddress = null
                where o.id = :id""").setParameter("id", orderId).executeUpdate());

        shipment()
                .andExpect(jsonPath("$.data.customerName").value("현재 출고처"))
                .andExpect(jsonPath("$.data.customerAddress").value("서울시 강남구 1"));
    }

    @Test
    void 출고_담당이_아니어도_같은_조직이면_조회할_수_있다() throws Exception {
        confirm();
        login(orgId, "ROLE_INBOUND_STAFF");

        shipment().andExpect(status().isOk());
    }

    @Test
    void 확정_전_요청은_409다() throws Exception {
        shipment()
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    @Test
    void 다른_조직의_요청과_없는_요청은_404다() throws Exception {
        confirm();
        login(Long.MAX_VALUE, "ROLE_OUTBOUND_STAFF");
        shipment().andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));

        login(orgId, "ROLE_OUTBOUND_STAFF");
        mockMvc.perform(get("/api/outbound-orders/{id}/shipment", 999999L)).andExpect(status().isNotFound());
    }

    @Test
    void 로그인하지_않으면_401이다() throws Exception {
        TestSecurityContextHolder.clearContext();

        shipment().andExpect(status().isUnauthorized());
    }

    @Test
    void 출고_상세에_최신_검수_결과가_나온다() throws Exception {
        mockMvc.perform(get("/api/outbound-orders/{id}", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("INSPECTING"))
                .andExpect(jsonPath("$.data.inspectionResult").value("PASSED"));
    }

    @Test
    void 확정하면_실출고_수량만큼_보관_위치_사용량이_줄어든다() {
        confirm();

        // 20에서 실출고 7과 5를 뺀 값
        assertThat(usedCapacity()).isEqualTo(8);
    }

    @Test
    void 하나도_담지_않은_라인이_있어도_확정되고_그_수량은_사용량에_남는다() {
        prepare(0);

        confirm();

        assertThat(usedCapacity()).isEqualTo(13);
    }

    private void editCustomer(String name, String address) {
        tx.executeWithoutResult(status -> em.find(OutboundOrder.class, orderId).getCustomer().update(name, address));
    }

    private int usedCapacity() {
        return tx.execute(status -> em.find(StorageLocation.class, locationId).getUsedCapacity());
    }

    private void confirm() {
        shipmentService.confirm(orgId, userId, orderId);
    }

    private ResultActions shipment() throws Exception {
        return mockMvc.perform(get("/api/outbound-orders/{id}/shipment", orderId));
    }

    private void login(long organizationId, String role) {
        JwtPrincipal principal = new JwtPrincipal(userId, organizationId, "shipment-detail-tester",
                List.of(new SimpleGrantedAuthority(role)));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    private <T> T save(T entity) {
        em.persist(entity);
        return entity;
    }
}
