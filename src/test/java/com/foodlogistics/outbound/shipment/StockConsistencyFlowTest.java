package com.foodlogistics.outbound.shipment;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransaction;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionType;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.picking.PickingLine;
import com.foodlogistics.outbound.picking.PickingRepository;
import com.foodlogistics.outbound.picking.PickingTask;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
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
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 만료 LOT 제외와 재고 수량 정합성을 실제 재고로 할당 → 피킹 → 검수 → 확정 흐름 전체에서 확인한다. (#14)
// 계산 경계는 FefoAllocatorTest, 단계별 동작은 AllocationServiceTest·ShipmentServiceTest가 확인한다.
@SpringBootTest
@AutoConfigureMockMvc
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
    EntityManager em;

    private Product product;
    private StorageLocation location;
    private Long orderId;

    @BeforeEach
    void setUp() {
        Organization organization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "정합성 흐름 조직"));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-FLOW").name("흐름 상품").storageType(StorageType.CHILLED).build());
        Customer customer = customerRepository.save(Customer.create(organization, "C-FLOW", "흐름 출고처", null));
        Warehouse warehouse = persist(Warehouse.builder().organization(organization).code("W").name("창고").build());
        location = persist(StorageLocation.builder().warehouse(warehouse).code("A-01")
                .storageType(StorageType.CHILLED).capacity(1000).build());
        OutboundOrder order = OutboundOrder.create(organization, customer, REQUESTED_AT);
        order.addLine(product, 10);
        orderId = outboundOrderRepository.save(order).getId();
        Long userId = userRepository.save(User.builder()
                .loginId("flow-" + organization.getId())
                .encodedPassword("test-hash")
                .name("정합성 흐름 테스트")
                .organization(organization)
                .build()).getId();

        JwtPrincipal principal = new JwtPrincipal(userId, organization.getId(), "flow-tester",
                List.of(new SimpleGrantedAuthority("ROLE_OUTBOUND_STAFF")));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    @Test
    void 만료_LOT가_섞여_있어도_정상_LOT에만_할당하고_출고_확정까지_만료_LOT를_건드리지_않는다() throws Exception {
        Long expired = stock("L-OLD", LocalDate.now().minusDays(1), 20);
        Long first = stock("L-1", LocalDate.now().plusDays(100), 6);
        Long second = stock("L-2", LocalDate.now().plusDays(200), 4);

        allocate();

        assertQuantities(expired, 20, 0);
        assertQuantities(first, 0, 6);
        assertQuantities(second, 0, 4);

        pickAndConfirm(0);

        assertQuantities(expired, 20, 0);
        assertQuantities(first, 0, 0);
        assertQuantities(second, 0, 0);
        assertThat(history(expired)).isEmpty();
        assertThat(history(first)).extracting(InventoryTransaction::getType)
                .containsExactly(InventoryTransactionType.ALLOCATION, InventoryTransactionType.SHIPMENT);
        assertThat(history(second)).extracting(InventoryTransaction::getType)
                .containsExactly(InventoryTransactionType.ALLOCATION, InventoryTransactionType.SHIPMENT);
        assertLedger(first, 6);
        assertLedger(second, 4);
        // 출고한 10개만큼 보관 위치 사용량 감소
        assertThat(usedCapacity()).isEqualTo(20);
    }

    @Test
    void 덜_나간_수량은_가용으로_돌아오고_해제_이력이_남는다() throws Exception {
        Long first = stock("L-1", LocalDate.now().plusDays(100), 6);
        Long second = stock("L-2", LocalDate.now().plusDays(200), 4);

        allocate();
        // 첫 라인에서 2개 부족
        pickAndConfirm(2);

        assertQuantities(first, 2, 0);
        assertQuantities(second, 0, 0);
        assertThat(history(first)).extracting(InventoryTransaction::getType).containsExactly(
                InventoryTransactionType.ALLOCATION, InventoryTransactionType.SHIPMENT, InventoryTransactionType.RELEASE);
        assertLedger(first, 6);
        assertLedger(second, 4);
        assertThat(usedCapacity()).isEqualTo(2);
    }

    @Test
    void 할당과_해제를_반복해도_가용과_할당의_합이_처음_재고와_같고_이력과_맞는다() throws Exception {
        Long first = stock("L-1", LocalDate.now().plusDays(100), 6);
        Long second = stock("L-2", LocalDate.now().plusDays(200), 8);

        allocate();
        assertQuantities(first, 0, 6);
        assertQuantities(second, 4, 4);

        mockMvc.perform(post(ORDER + "/release", orderId)).andExpect(status().isOk());
        assertQuantities(first, 6, 0);
        assertQuantities(second, 8, 0);

        // 해제 뒤 다시 할당해도 수량이 두 번 잡히지 않는다
        allocate();
        assertQuantities(first, 0, 6);
        assertQuantities(second, 4, 4);
        assertThat(history(first)).extracting(InventoryTransaction::getType).containsExactly(
                InventoryTransactionType.ALLOCATION, InventoryTransactionType.RELEASE,
                InventoryTransactionType.ALLOCATION);
        assertLedger(first, 6);
        assertLedger(second, 8);
        // 할당과 해제는 위치에 놓인 수량을 바꾸지 않는다
        assertThat(usedCapacity()).isEqualTo(14);
    }

    // ---------- 준비 ----------

    private <T> T persist(T entity) {
        em.persist(entity);
        return entity;
    }

    // LOT 하나를 보관 위치에 쌓고 재고 id를 돌려준다
    private Long stock(String lotNumber, LocalDate expirationDate, int quantity) {
        InventoryLot lot = persist(new InventoryLot(product, lotNumber, expirationDate.minusMonths(2), expirationDate));
        InventoryBalance balance = InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build();
        balance.increaseAvailable(quantity);
        location.increaseUsedCapacity(quantity);
        return persist(balance).getId();
    }

    private void allocate() throws Exception {
        mockMvc.perform(post(ORDER + "/allocate", orderId)).andExpect(status().isOk());
    }

    // 첫 라인만 shortage만큼 덜 담고 검수 통과 후 확정
    private void pickAndConfirm(int shortage) throws Exception {
        PickingTask task = pickingRepository.findByOutboundOrderId(orderId).orElseThrow();
        mockMvc.perform(post(TASK + "/start", task.getId())).andExpect(status().isOk());
        List<PickingLine> lines = new ArrayList<>(task.getLines());
        String body = lines.stream()
                .map(line -> {
                    int missing = line == lines.getFirst() ? shortage : 0;
                    return "{\"pickingLineId\":" + line.getId()
                            + ",\"quantity\":" + (line.getAllocation().getQuantity() - missing)
                            + ",\"shortReason\":" + (missing > 0 ? "\"위치에 없음\"" : "null") + "}";
                })
                .collect(Collectors.joining(",", "{\"lines\":[", "]}"));
        mockMvc.perform(post(TASK + "/complete", task.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
        mockMvc.perform(post(ORDER + "/inspection", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"PASSED\",\"reason\":null}"))
                .andExpect(status().isCreated());
        mockMvc.perform(post(ORDER + "/confirm", orderId)).andExpect(status().isOk());
    }

    // ---------- 확인 ----------

    // 저장된 값을 다시 읽어 확인
    private void assertQuantities(Long balanceId, int available, int allocated) {
        em.flush();
        em.clear();
        InventoryBalance balance = em.find(InventoryBalance.class, balanceId);
        assertThat(balance.getAvailableQuantity()).as("가용 수량").isEqualTo(available);
        assertThat(balance.getAllocatedQuantity()).as("할당 수량").isEqualTo(allocated);
    }

    // 거래 이력의 증감 합이 실제 수량 변화와 같은지 확인
    private void assertLedger(Long balanceId, int initial) {
        List<InventoryTransaction> history = history(balanceId);
        InventoryBalance balance = em.find(InventoryBalance.class, balanceId);
        assertThat(initial + history.stream().mapToInt(InventoryTransaction::getAvailableDelta).sum())
                .isEqualTo(balance.getAvailableQuantity());
        assertThat(history.stream().mapToInt(InventoryTransaction::getAllocatedDelta).sum())
                .isEqualTo(balance.getAllocatedQuantity());
    }

    private List<InventoryTransaction> history(Long balanceId) {
        return em.createQuery("select t from InventoryTransaction t where t.inventoryBalance.id = :id order by t.id",
                        InventoryTransaction.class)
                .setParameter("id", balanceId)
                .getResultList();
    }

    private int usedCapacity() {
        return em.find(StorageLocation.class, location.getId()).getUsedCapacity();
    }
}
