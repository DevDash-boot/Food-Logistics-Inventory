package com.foodlogistics.outbound.lotTrace;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLotRepository;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.outbound.allocation.AllocationTestConfig;
import com.foodlogistics.outbound.allocation.FakeAllocationStockPort;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.picking.PickingLine;
import com.foodlogistics.outbound.picking.PickingRepository;
import com.foodlogistics.outbound.picking.PickingTask;
import com.foodlogistics.outbound.shipment.FakeShipmentStockPort;
import com.foodlogistics.outbound.shipment.ShipmentTestConfig;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 할당 → 피킹 → 검수 → 출고 확정 뒤의 LOT별 출고처 추적을 HTTP 수준에서 확인한다. (#8)
@SpringBootTest
@AutoConfigureMockMvc
@Import({AllocationTestConfig.class, ShipmentTestConfig.class})
@Transactional
class LotTraceApiTest {

    private static final String ORDER = "/api/outbound-orders/{id}";
    private static final String TASK = "/api/picking-tasks/{id}";
    private static final LocalDateTime REQUESTED_AT = LocalDateTime.now().plusDays(7);

    // 이 테스트는 도메인 API 동작을 검증한다.
    // 구독 접근 정책은 별도 테스트에서 확인하므로 여기서는 구독 서비스를 mock 처리한다.
    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    OrganizationRepository organizationRepository;
    @Autowired
    CustomerRepository customerRepository;
    @Autowired
    OutboundOrderRepository outboundOrderRepository;
    @Autowired
    UserRepository userRepository;
    @Autowired
    ProductRepository productRepository;
    @Autowired
    InventoryLotRepository inventoryLotRepository;
    @Autowired
    PickingRepository pickingRepository;
    @Autowired
    FakeAllocationStockPort allocationStock;
    @Autowired
    FakeShipmentStockPort shipmentStock;

    private Organization organization;
    private Customer customer;
    private Product product;
    private Long userId;
    private Long lotA;
    private Long lotB;

    @BeforeEach
    void setUp() {
        allocationStock.reset();
        shipmentStock.reset();
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "LOT 추적 조직"));
        customer = customerRepository.save(Customer.create(organization, "C001", "가나마트", null));
        product = saveProduct(organization);
        lotA = saveLot(product, "LOT-A");
        lotB = saveLot(product, "LOT-B");
        userId = userRepository.save(User.builder()
                .loginId("lot-trace-" + organization.getId())
                .encodedPassword("test-hash")
                .name("LOT 추적 테스트")
                .organization(organization)
                .build()).getId();
        login(organization.getId(), "ROLE_OUTBOUND_STAFF");
    }

    // ---------- 조회되는 경우 ----------

    @Test
    void 출고_확정된_LOT는_출고처와_수량과_출고일이_나온다() throws Exception {
        stock(1, lotA, 30, 10);
        Long orderId = newOrder(customer);
        ship(orderId, 10);

        trace(lotA)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lotId").value(lotA))
                .andExpect(jsonPath("$.data.lotNumber").value("LOT-A"))
                .andExpect(jsonPath("$.data.shipments.length()").value(1))
                .andExpect(jsonPath("$.data.shipments[0].outboundOrderId").value(orderId))
                .andExpect(jsonPath("$.data.shipments[0].customerId").value(customer.getId()))
                .andExpect(jsonPath("$.data.shipments[0].customerName").value("가나마트"))
                .andExpect(jsonPath("$.data.shipments[0].quantity").value(10))
                .andExpect(jsonPath("$.data.shipments[0].shippedAt").exists());
    }

    @Test
    void LOT_2개로_나뉜_출고는_각_LOT의_수량만_나온다() throws Exception {
        stock(1, lotA, 30, 6);
        stock(2, lotB, 60, 4);
        ship(newOrder(customer), 6, 4);

        trace(lotA).andExpect(jsonPath("$.data.shipments[0].quantity").value(6));
        trace(lotB).andExpect(jsonPath("$.data.shipments[0].quantity").value(4));
    }

    @Test
    void 같은_LOT가_위치_2곳에서_나가면_한_건으로_합산한다() throws Exception {
        stock(1, lotA, 30, 6);
        stock(2, lotA, 30, 4);
        ship(newOrder(customer), 6, 4);

        trace(lotA)
                .andExpect(jsonPath("$.data.shipments.length()").value(1))
                .andExpect(jsonPath("$.data.shipments[0].quantity").value(10));
    }

    @Test
    void 같은_LOT가_출고_요청_2건으로_나가면_2건이_나온다() throws Exception {
        stock(1, lotA, 30, 20);
        Customer other = customerRepository.save(Customer.create(organization, "C002", "다라마트", null));
        Long first = newOrder(customer);
        Long second = newOrder(other);
        ship(first, 10);
        ship(second, 10);

        trace(lotA)
                .andExpect(jsonPath("$.data.shipments.length()").value(2))
                .andExpect(jsonPath("$.data.shipments[*].outboundOrderId",
                        containsInAnyOrder(first.intValue(), second.intValue())))
                .andExpect(jsonPath("$.data.shipments[*].customerName", containsInAnyOrder("가나마트", "다라마트")));
    }

    @Test
    void 부족_피킹은_할당_수량이_아니라_실제_피킹_수량이_나온다() throws Exception {
        stock(1, lotA, 30, 6);
        stock(2, lotB, 60, 4);
        ship(newOrder(customer), 5, 4);

        trace(lotA).andExpect(jsonPath("$.data.shipments[0].quantity").value(5));
    }

    // ---------- 조회되지 않는 경우 ----------

    @Test
    void 하나도_피킹하지_못한_LOT에는_그_출고가_나오지_않는다() throws Exception {
        stock(1, lotA, 30, 6);
        stock(2, lotB, 60, 4);
        ship(newOrder(customer), 6, 0);

        expectNoShipments(lotB);
    }

    @Test
    void 검수까지만_하고_확정하지_않은_출고는_나오지_않는다() throws Exception {
        stock(1, lotA, 30, 10);
        inspectedOrder(newOrder(customer), 10);

        expectNoShipments(lotA);
    }

    @Test
    void 할당을_해제하고_취소한_출고는_나오지_않는다() throws Exception {
        stock(1, lotA, 30, 10);
        Long orderId = newOrder(customer);
        mockMvc.perform(post(ORDER + "/allocate", orderId)).andExpect(status().isOk());
        mockMvc.perform(post(ORDER + "/release", orderId)).andExpect(status().isOk());
        mockMvc.perform(post(ORDER + "/cancel", orderId)).andExpect(status().isOk());

        expectNoShipments(lotA);
    }

    @Test
    void 출고_이력이_없는_LOT는_빈_목록이다() throws Exception {
        expectNoShipments(lotA);
    }

    // ---------- LOT 후보 검색 ----------

    @Test
    void LOT_번호_일부로_찾고_출고된_LOT가_먼저_나온다() throws Exception {
        stock(1, lotA, 30, 10);
        ship(newOrder(customer), 10);

        search("lot-")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].lotId").value(lotA))
                .andExpect(jsonPath("$.data[0].productName").value("우유"))
                .andExpect(jsonPath("$.data[0].shippedCount").value(1))
                .andExpect(jsonPath("$.data[1].shippedCount").value(0));
        search("-B").andExpect(jsonPath("$.data[0].lotId").value(lotB));
        search("없는번호").andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void 다른_조직의_LOT는_검색되지_않는다() throws Exception {
        Organization other = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));
        saveLot(saveProduct(other), "LOT-OTHER");

        search("OTHER").andExpect(jsonPath("$.data.length()").value(0));
    }

    private ResultActions search(String keyword) throws Exception {
        return mockMvc.perform(get("/api/outbound-orders/lot-trace/lots").param("keyword", keyword));
    }

    // ---------- 권한·조직·입력 ----------

    @Test
    void 출고_담당이_아니어도_같은_조직이면_조회할_수_있다() throws Exception {
        login(organization.getId(), "ROLE_INBOUND_STAFF");

        trace(lotA).andExpect(status().isOk());
    }

    @Test
    void 없는_LOT는_404다() throws Exception {
        trace(999999L).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void 다른_조직의_LOT는_404다() throws Exception {
        Organization other = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));
        Long otherLot = saveLot(saveProduct(other), "LOT-OTHER");

        trace(otherLot).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void lotId가_없거나_숫자가_아니면_400이다() throws Exception {
        mockMvc.perform(get("/api/outbound-orders/lot-trace")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/outbound-orders/lot-trace").param("lotId", "abc"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 로그인하지_않으면_401이다() throws Exception {
        TestSecurityContextHolder.clearContext();

        trace(lotA).andExpect(status().isUnauthorized());
    }

    // ---------- 준비 ----------

    private Product saveProduct(Organization owner) {
        return productRepository.save(Product.builder()
                .organization(owner)
                .sku("SKU-" + owner.getId())
                .name("우유")
                .storageType(StorageType.CHILLED)
                .build());
    }

    private Long saveLot(Product owner, String lotNumber) {
        return inventoryLotRepository.save(InventoryLot.builder()
                .product(owner)
                .lotNumber(lotNumber)
                .manufacturedDate(LocalDate.now().minusDays(1))
                .expirationDate(LocalDate.now().plusYears(1))
                .build()).getId();
    }

    private void stock(long balanceId, Long lotId, int daysLeft, int quantity) {
        allocationStock.addLot(balanceId, lotId, product.getId(), REQUESTED_AT.toLocalDate().plusDays(daysLeft), quantity);
    }

    private Long newOrder(Customer to) {
        OutboundOrder order = OutboundOrder.create(organization, to, REQUESTED_AT);
        order.addLine(product, 10);
        return outboundOrderRepository.save(order).getId();
    }

    // 할당 → 피킹(라인 순서대로 quantities만큼) → 검수 합격
    private void inspectedOrder(Long orderId, int... quantities) throws Exception {
        mockMvc.perform(post(ORDER + "/allocate", orderId)).andExpect(status().isOk());
        PickingTask task = pickingRepository.findByOutboundOrderId(orderId).orElseThrow();
        mockMvc.perform(post(TASK + "/start", task.getId())).andExpect(status().isOk());
        List<PickingLine> lines = new ArrayList<>(task.getLines());
        String body = IntStream.range(0, quantities.length)
                .mapToObj(i -> "{\"pickingLineId\":" + lines.get(i).getId() + ",\"quantity\":" + quantities[i]
                        + ",\"shortReason\":\"위치에 없음\"}")
                .collect(Collectors.joining(",", "{\"lines\":[", "]}"));
        mockMvc.perform(post(TASK + "/complete", task.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
        mockMvc.perform(post(ORDER + "/inspection", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"PASSED\"}"))
                .andExpect(status().isCreated());
    }

    private void ship(Long orderId, int... quantities) throws Exception {
        inspectedOrder(orderId, quantities);
        mockMvc.perform(post(ORDER + "/confirm", orderId)).andExpect(status().isOk());
    }

    private void login(Long organizationId, String role) {
        JwtPrincipal principal = new JwtPrincipal(userId, organizationId, "lot-trace-tester",
                List.of(new SimpleGrantedAuthority(role)));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    // ---------- 요청·확인 ----------

    private ResultActions trace(Long lotId) throws Exception {
        return mockMvc.perform(get("/api/outbound-orders/lot-trace").param("lotId", lotId.toString()));
    }

    private void expectNoShipments(Long lotId) throws Exception {
        trace(lotId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.shipments.length()").value(0));
    }
}
