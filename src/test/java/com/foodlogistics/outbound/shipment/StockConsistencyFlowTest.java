package com.foodlogistics.outbound.shipment;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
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
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 만료 LOT 제외와 재고 수량 정합성을 할당 → 피킹 → 검수 → 확정 흐름 전체로 확인한다. (#14)
// 계산 경계는 FefoAllocatorTest, 단계별 동작은 AllocationServiceTest·ShipmentServiceTest가 확인한다.
// 한계: 재고 포트가 Fake라 실제 DB 차감과 거래 이력은 확인하지 못한다. B 재고 연동 후 같은 시나리오로 옮긴다.
@SpringBootTest
@AutoConfigureMockMvc
@Import({AllocationTestConfig.class, ShipmentTestConfig.class})
@Transactional
class StockConsistencyFlowTest {

    private static final String ORDER = "/api/outbound-orders/{id}";
    private static final String TASK = "/api/picking-tasks/{id}";
    private static final LocalDateTime REQUESTED_AT = LocalDateTime.now().plusDays(7);

    // 구독 접근 정책은 별도 테스트에서 확인하므로 mock 처리한다.
    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ProductRepository productRepository;
    @Autowired
    OrganizationRepository organizationRepository;
    @Autowired
    CustomerRepository customerRepository;
    @Autowired
    OutboundOrderRepository outboundOrderRepository;
    @Autowired
    UserRepository userRepository;
    @Autowired
    PickingRepository pickingRepository;
    @Autowired
    FakeAllocationStockPort allocationStock;
    @Autowired
    FakeShipmentStockPort shipmentStock;

    private Product product;
    private Long orderId;
    private Long userId;
    private Long organizationId;

    @BeforeEach
    void setUp() {
        allocationStock.reset();
        shipmentStock.reset();
        Organization organization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "정합성 흐름 조직"));
        organizationId = organization.getId();
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-FLOW").name("흐름 상품").storageType(StorageType.CHILLED).build());
        Customer customer = customerRepository.save(Customer.create(organization, "C-FLOW", "흐름 출고처", null));
        OutboundOrder order = OutboundOrder.create(organization, customer, REQUESTED_AT);
        order.addLine(product, 10);
        orderId = outboundOrderRepository.save(order).getId();
        userId = userRepository.save(User.builder()
                .loginId("flow-" + organization.getId())
                .encodedPassword("test-hash")
                .name("정합성 흐름 테스트")
                .organization(organization)
                .build()).getId();

        JwtPrincipal principal = new JwtPrincipal(userId, organizationId, "flow-tester",
                List.of(new SimpleGrantedAuthority("ROLE_OUTBOUND_STAFF")));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    @Test
    void 만료_LOT가_섞여_있어도_정상_LOT에만_할당하고_출고_확정까지_만료_LOT를_건드리지_않는다() throws Exception {
        allocationStock.addLot(1, 1, product.getId(), LocalDate.now().minusDays(1), 20);
        allocationStock.addLot(2, 2, product.getId(), LocalDate.now().plusDays(100), 6);
        allocationStock.addLot(3, 3, product.getId(), LocalDate.now().plusDays(200), 4);

        allocate();

        // 만료 LOT는 가용 수량도 할당 수량도 그대로다
        assertThat(allocationStock.balance(1).getAvailable()).isEqualTo(20);
        assertThat(allocationStock.balance(1).getAllocated()).isZero();
        assertThat(allocationStock.balance(2).getAllocated()).isEqualTo(6);
        assertThat(allocationStock.balance(3).getAllocated()).isEqualTo(4);

        pickAndConfirm(6, 4);

        // 확정 차감은 정상 LOT만, 합계는 요청 수량과 같고 만료 LOT는 차감 호출이 없다
        assertThat(shipmentStock.shipCalls())
                .extracting(FakeShipmentStockPort.ShipCall::inventoryBalanceId)
                .containsExactly(2L, 3L);
        assertThat(shipmentStock.shipCalls().stream()
                .mapToInt(FakeShipmentStockPort.ShipCall::shippedQuantity).sum()).isEqualTo(10);
        assertThat(allocationStock.balance(1).getAvailable()).isEqualTo(20);
    }

    @Test
    void 할당과_해제를_반복해도_LOT별_가용과_할당의_합이_처음_재고와_같다() throws Exception {
        allocationStock.addLot(1, 1, product.getId(), LocalDate.now().plusDays(100), 6);
        allocationStock.addLot(2, 2, product.getId(), LocalDate.now().plusDays(200), 8);

        allocate();
        assertConserved(1, 6);
        assertConserved(2, 8);
        assertThat(allocatedTotal()).isEqualTo(10);

        mockMvc.perform(post(ORDER + "/release", orderId)).andExpect(status().isOk());
        assertConserved(1, 6);
        assertConserved(2, 8);
        assertThat(allocatedTotal()).isZero();
        assertThat(allocationStock.balance(1).getAvailable()).isEqualTo(6);
        assertThat(allocationStock.balance(2).getAvailable()).isEqualTo(8);

        // 해제 뒤 다시 할당해도 수량이 두 번 잡히지 않는다
        allocate();
        assertConserved(1, 6);
        assertConserved(2, 8);
        assertThat(allocatedTotal()).isEqualTo(10);
    }

    // ---------- 준비·확인 ----------

    private void allocate() throws Exception {
        mockMvc.perform(post(ORDER + "/allocate", orderId)).andExpect(status().isOk());
    }

    private void pickAndConfirm(int first, int second) throws Exception {
        PickingTask task = pickingRepository.findByOutboundOrderId(orderId).orElseThrow();
        mockMvc.perform(post(TASK + "/start", task.getId())).andExpect(status().isOk());
        List<PickingLine> lines = new ArrayList<>(task.getLines());
        mockMvc.perform(post(TASK + "/complete", task.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lines\":[" + lineJson(lines.get(0), first) + "," + lineJson(lines.get(1), second) + "]}"))
                .andExpect(status().isOk());
        mockMvc.perform(post(ORDER + "/inspection", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"PASSED\",\"reason\":null}"))
                .andExpect(status().isCreated());
        mockMvc.perform(post(ORDER + "/confirm", orderId)).andExpect(status().isOk());
    }

    private String lineJson(PickingLine line, int quantity) {
        return "{\"pickingLineId\":" + line.getId() + ",\"quantity\":" + quantity + ",\"shortReason\":null}";
    }

    private void assertConserved(long balanceId, int initial) {
        FakeAllocationStockPort.Balance b = allocationStock.balance(balanceId);
        assertThat(b.getAvailable() + b.getAllocated())
                .as("LOT %d의 가용 + 할당", balanceId)
                .isEqualTo(initial);
    }

    private int allocatedTotal() {
        return allocationStock.balance(1).getAllocated() + allocationStock.balance(2).getAllocated();
    }
}
