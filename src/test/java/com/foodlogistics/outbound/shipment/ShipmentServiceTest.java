package com.foodlogistics.outbound.shipment;

import com.foodlogistics.common.DisableForeignKeys;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLogRepository;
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
import com.foodlogistics.outbound.shippingInspection.ShippingInspection;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Pageable;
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
import java.util.Optional;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 할당 → 피킹 → 검수 → 출고 확정을 HTTP 수준에서 확인한다. (#10)
// 롤백과 동시 확정은 ShipmentTransactionTest가 확인한다.
@SpringBootTest
@AutoConfigureMockMvc
@Import({AllocationTestConfig.class, ShipmentTestConfig.class})
@Transactional
@DisableForeignKeys
class ShipmentServiceTest {

    private static final String ORDER = "/api/outbound-orders/{id}";
    private static final String TASK = "/api/picking-tasks/{id}";
    private static final LocalDateTime REQUESTED_AT = LocalDateTime.now().plusDays(7);

    // 이 테스트는 도메인 API 동작을 검증한다.
    // 구독 접근 정책은 별도 테스트에서 확인하므로 여기서는 구독 서비스를 mock 처리한다.
    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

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
    UserRepository userRepository;
    @Autowired
    PickingRepository pickingRepository;
    @Autowired
    AuditLogRepository auditLogRepository;
    @Autowired
    ShippingInspectionRepository shippingInspectionRepository;
    @Autowired
    FakeAllocationStockPort allocationStock;
    @Autowired
    FakeShipmentStockPort shipmentStock;

    private Organization organization;
    private Customer customer;
    private Long userId;
    private Long orderId;

    @BeforeEach
    void setUp() {
        allocationStock.reset();
        shipmentStock.reset();
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "출고 확정 조직"));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        customer = customerRepository.save(Customer.create(organization, "C001", "테스트 출고처", null));
        orderId = newOrder(REQUESTED_AT);
        userId = userRepository.save(User.builder()
                .loginId("shipment-api-" + organization.getId())
                .encodedPassword("test-hash")
                .name("출고 확정 테스트")
                .organization(organization)
                .build()).getId();
        login(organization.getId(), "ROLE_OUTBOUND_STAFF");
    }

    // ---------- 정상 ----------

    @Test
    void 합격한_요청을_확정하면_SHIPPED가_되고_할당_수량만큼_차감을_요청한다() throws Exception {
        inspected(6, 4, null);

        confirm()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(orderId))
                .andExpect(jsonPath("$.data.status").value("SHIPPED"))
                .andExpect(jsonPath("$.data.shippedAt").exists())
                .andExpect(jsonPath("$.data.lines.length()").value(2))
                .andExpect(jsonPath("$.data.lines[0].quantity").value(6))
                .andExpect(jsonPath("$.data.lines[1].quantity").value(4));

        assertThat(shipmentStock.shipCalls()).containsExactly(
                new FakeShipmentStockPort.ShipCall(orderId, 1L, 6, 6),
                new FakeShipmentStockPort.ShipCall(orderId, 2L, 4, 4));
        expectAllocationStatus("SHIPPED");
        assertThat(shippedAuditCount()).isEqualTo(1);
    }

    @Test
    void 부족_피킹은_할당_수량과_실출고_수량을_나눠_전달한다() throws Exception {
        inspected(5, 0, "위치에 없음");

        confirm()
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lines[0].quantity").value(5))
                .andExpect(jsonPath("$.data.lines[1].quantity").value(0));

        assertThat(shipmentStock.shipCalls()).containsExactly(
                new FakeShipmentStockPort.ShipCall(orderId, 1L, 6, 5),
                new FakeShipmentStockPort.ShipCall(orderId, 2L, 4, 0));
    }

    // ---------- 확정할 수 없는 상태 ----------

    @Test
    void 검수_전에는_409이고_아무것도_바뀌지_않는다() throws Exception {
        completed(6, 4, null);

        expectNotConfirmable("PICKED");
    }

    @Test
    void 검수_불합격이면_409이고_차감하지_않는다() throws Exception {
        completed(6, 4, null);
        inspect("FAILED", "수량 불일치");

        expectNotConfirmable("ALLOCATED");
    }

    @Test
    void 이미_확정한_요청은_409이고_다시_차감하지_않는다() throws Exception {
        inspected(6, 4, null);
        confirm().andExpect(status().isOk());

        confirm().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATE"));

        assertThat(shipmentStock.shipCalls()).hasSize(2);
        assertThat(shippedAuditCount()).isEqualTo(1);
    }

    @Test
    void 해제한_할당은_확정할_수_없고_다시_할당한_것만_차감한다() throws Exception {
        addLots();
        mockMvc.perform(post(ORDER + "/allocate", orderId)).andExpect(status().isOk());
        mockMvc.perform(post(ORDER + "/release", orderId)).andExpect(status().isOk());

        confirm().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATE"));
        assertThat(shipmentStock.shipCalls()).isEmpty();
        assertThat(shippedAuditCount()).isZero();

        // 재할당 후 확정하면 해제된 할당은 차감 대상에 들어가지 않는다
        pickAll(6, 4, null);
        inspect("PASSED", null);
        confirm().andExpect(status().isOk()).andExpect(jsonPath("$.data.lines.length()").value(2));

        assertThat(shipmentStock.shipCalls()).hasSize(2);
        mockMvc.perform(get(ORDER + "/allocations", orderId))
                .andExpect(jsonPath("$.data[?(@.status == 'RELEASED')].id", hasSize(2)))
                .andExpect(jsonPath("$.data[?(@.status == 'SHIPPED')].id", hasSize(2)));
    }

    // ---------- 유통기한 재검사 ----------

    @Test
    void 잔여_일수가_출고_기준과_같으면_확정된다() throws Exception {
        inspected(6, 4, null);
        shipmentStock.lot(1, REQUESTED_AT.toLocalDate().plusDays(5), 5);

        confirm().andExpect(status().isOk());
    }

    @Test
    void 한_LOT라도_하루_모자라면_409이고_전부_차감하지_않는다() throws Exception {
        inspected(6, 4, null);
        shipmentStock.lot(2, REQUESTED_AT.toLocalDate().plusDays(4), 5);

        expectNotConfirmable("PICKED");
    }

    @Test
    void 요청일이_지났으면_오늘을_기준으로_재검사한다() throws Exception {
        orderId = newOrder(LocalDateTime.now().minusDays(10));
        inspected(6, 4, null);
        // 요청일 기준으로는 통과하지만 오늘 기준으로는 하루 모자란다
        shipmentStock.lot(1, LocalDate.now().plusDays(4), 5);

        expectNotConfirmable("PICKED");
    }

    @Test
    void 한_개도_피킹하지_않은_LOT가_기준_미달이어도_확정된다() throws Exception {
        inspected(6, 0, "만료 확인");
        shipmentStock.lot(2, REQUESTED_AT.toLocalDate().plusDays(4), 5);

        confirm().andExpect(status().isOk());

        assertThat(shipmentStock.shipCalls()).containsExactly(
                new FakeShipmentStockPort.ShipCall(orderId, 1L, 6, 6),
                new FakeShipmentStockPort.ShipCall(orderId, 2L, 4, 0));
    }

    @Test
    void 피킹하지_않은_LOT만_기준_미달이면_해제할_수_없다() throws Exception {
        inspected(6, 0, "만료 확인");
        shipmentStock.lot(2, REQUESTED_AT.toLocalDate().plusDays(4), 5);

        release().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    // ---------- 확정이 거부된 뒤 해제·재할당 ----------

    @Test
    void 기준_미달로_거부된_요청은_해제하고_다시_할당해_확정할_수_있다() throws Exception {
        inspected(6, 4, null);
        shipmentStock.lot(2, REQUESTED_AT.toLocalDate().plusDays(4), 5);
        confirm().andExpect(status().isConflict());

        release().andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REQUESTED"))
                .andExpect(jsonPath("$.data.allocations.length()").value(2));
        assertThat(allocationStock.balance(1).getAllocated()).isZero();
        assertThat(allocationStock.balance(2).getAllocated()).isZero();

        shipmentStock.lot(2, REQUESTED_AT.toLocalDate().plusDays(100), 5);
        pickAll(6, 4, null);
        inspect("PASSED", null);
        confirm().andExpect(status().isOk());

        assertThat(shipmentStock.shipCalls()).hasSize(2);
    }

    @Test
    void 해제_전의_검수_합격은_재할당한_출고에_쓰이지_않는다() throws Exception {
        inspected(6, 4, null);
        shipmentStock.lot(2, REQUESTED_AT.toLocalDate().plusDays(4), 5);
        release().andExpect(status().isOk());

        shipmentStock.lot(2, REQUESTED_AT.toLocalDate().plusDays(100), 5);
        pickAll(6, 4, null);

        confirm().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATE"));
        assertThat(shipmentStock.shipCalls()).isEmpty();
    }

    @Test
    void 출고_기준을_만족하는_검수_중_요청은_해제할_수_없다() throws Exception {
        inspected(6, 4, null);

        release().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATE"));

        expectAllocationStatus("PICKED");
        assertThat(allocationStock.balance(1).getAllocated()).isEqualTo(6);
    }

    // ---------- 권한·조직 ----------

    @Test
    void 다른_담당_역할은_403이다() throws Exception {
        inspected(6, 4, null);
        login(organization.getId(), "ROLE_INBOUND_STAFF");

        confirm().andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        assertThat(shipmentStock.shipCalls()).isEmpty();
    }

    @Test
    void 다른_조직의_요청은_404다() throws Exception {
        inspected(6, 4, null);
        login(organization.getId() + 1000, "ROLE_OUTBOUND_STAFF");

        confirm().andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        assertThat(shipmentStock.shipCalls()).isEmpty();
    }

    // ---------- 준비 ----------

    private Long newOrder(LocalDateTime requestedAt) {
        OutboundOrder order = OutboundOrder.create(organization, customer, requestedAt);
        order.addLine(product, 10);
        return outboundOrderRepository.save(order).getId();
    }

    private void login(Long organizationId, String role) {
        JwtPrincipal principal = new JwtPrincipal(userId, organizationId, "shipment-tester",
                List.of(new SimpleGrantedAuthority(role)));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    // 6개(먼저 만료)와 4개 LOT으로 할당하고 피킹까지 완료한다
    private void completed(int first, int second, String shortReason) throws Exception {
        addLots();
        pickAll(first, second, shortReason);
    }

    private void addLots() {
        allocationStock.addLot(1, 1, product.getId(), LocalDate.now().plusDays(100), 6);
        allocationStock.addLot(2, 2, product.getId(), LocalDate.now().plusDays(200), 4);
    }

    private void pickAll(int first, int second, String shortReason) throws Exception {
        mockMvc.perform(post(ORDER + "/allocate", orderId)).andExpect(status().isOk());
        PickingTask task = pickingRepository.findByOutboundOrderId(orderId).orElseThrow();
        mockMvc.perform(post(TASK + "/start", task.getId())).andExpect(status().isOk());
        List<PickingLine> lines = new ArrayList<>(task.getLines());
        mockMvc.perform(post(TASK + "/complete", task.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lines\":[" + lineJson(lines.get(0), first, shortReason) + ","
                                + lineJson(lines.get(1), second, shortReason) + "]}"))
                .andExpect(status().isOk());
    }

    private void inspected(int first, int second, String shortReason) throws Exception {
        completed(first, second, shortReason);
        inspect("PASSED", null);
    }

    private void inspect(String result, String reason) throws Exception {
        mockMvc.perform(post(ORDER + "/inspection", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"" + result + "\",\"reason\":" + quote(reason) + "}"))
                .andExpect(status().isCreated());
    }

    private String lineJson(PickingLine line, int quantity, String shortReason) {
        return "{\"pickingLineId\":" + line.getId() + ",\"quantity\":" + quantity
                + ",\"shortReason\":" + quote(shortReason) + "}";
    }

    private String quote(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    // ---------- 실출고 없는 요청 ----------

    @Test
    void 실제로_담은_수량이_없으면_확정할_수_없다() throws Exception {
        inspected(0, 0, "위치에 없음");

        expectNotConfirmable("PICKED");
    }

    @Test
    void 실제로_담은_수량이_없으면_검수_합격_뒤에도_해제할_수_있다() throws Exception {
        inspected(0, 0, "위치에 없음");

        release().andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("REQUESTED"));

        expectAllocationStatus("RELEASED");
        assertThat(allocationStock.balance(1).getAllocated()).isZero();
        assertThat(allocationStock.balance(2).getAllocated()).isZero();
        assertThat(pickingRepository.findByOutboundOrderId(orderId)).isEmpty();
        assertThat(latestInspection().map(ShippingInspection::getReason)).contains("실출고 수량 없음으로 할당 해제");
    }

    @Test
    void 검수_전이라도_담은_수량이_없으면_해제할_수_있다() throws Exception {
        completed(0, 0, "위치에 없음");

        release().andExpect(status().isOk());

        assertThat(latestInspection()).isEmpty();
    }

    // ---------- 요청·확인 ----------

    private ResultActions release() throws Exception {
        return mockMvc.perform(post(ORDER + "/release", orderId));
    }

    private ResultActions confirm() throws Exception {
        return mockMvc.perform(post(ORDER + "/confirm", orderId));
    }

    private void expectNotConfirmable(String allocationStatus) throws Exception {
        confirm().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATE"));

        assertThat(shipmentStock.shipCalls()).isEmpty();
        assertThat(outboundOrderRepository.findById(orderId).orElseThrow().getShippedAt()).isNull();
        expectAllocationStatus(allocationStatus);
        assertThat(shippedAuditCount()).isZero();
    }

    private void expectAllocationStatus(String allocationStatus) throws Exception {
        mockMvc.perform(get(ORDER + "/allocations", orderId))
                .andExpect(jsonPath("$.data[0].status").value(allocationStatus))
                .andExpect(jsonPath("$.data[1].status").value(allocationStatus));
    }

    private Optional<ShippingInspection> latestInspection() {
        return shippingInspectionRepository.findTopByOutboundOrderIdOrderByIdDesc(orderId);
    }

    private long shippedAuditCount() {
        return auditLogRepository.searchByOrganization(organization.getId(), Pageable.unpaged()).getContent()
                .stream().filter(log -> log.getAction().equals("OUTBOUND_SHIPPED")).count();
    }
}
