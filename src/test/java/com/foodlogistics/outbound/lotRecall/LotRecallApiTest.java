package com.foodlogistics.outbound.lotRecall;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.RoleCode;
import com.foodlogistics.account.user.RoleRepository;
import com.foodlogistics.account.user.UserRole;
import com.foodlogistics.account.user.UserRoleRepository;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLog;
import com.foodlogistics.common.audit.AuditLogRepository;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLotRepository;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.outbound.allocation.Allocation;
import com.foodlogistics.outbound.allocation.AllocationRepository;
import com.foodlogistics.outbound.allocation.AllocationStatus;
import com.foodlogistics.outbound.allocation.AllocationTestConfig;
import com.foodlogistics.outbound.allocation.FakeAllocationStockPort;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import com.foodlogistics.outbound.picking.PickingLine;
import com.foodlogistics.outbound.picking.PickingRepository;
import com.foodlogistics.outbound.picking.PickingStatus;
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
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// LOT 리콜 등록·해제와 할당·출고 확정 차단을 HTTP 수준에서 확인한다. (#8)
@SpringBootTest
@AutoConfigureMockMvc
@Import({AllocationTestConfig.class, ShipmentTestConfig.class})
@Transactional
class LotRecallApiTest {

    private static final String ORDER = "/api/outbound-orders/{id}";
    private static final String TASK = "/api/picking-tasks/{id}";
    private static final String RECALLS = "/api/lot-recalls";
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
    AllocationRepository allocationRepository;
    @Autowired
    UserRepository userRepository;
    @Autowired
    RoleRepository roleRepository;
    @Autowired
    UserRoleRepository userRoleRepository;
    @Autowired
    ProductRepository productRepository;
    @Autowired
    InventoryLotRepository inventoryLotRepository;
    @Autowired
    PickingRepository pickingRepository;
    @Autowired
    LotRecallRepository lotRecallRepository;
    @Autowired
    AuditLogRepository auditLogRepository;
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
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "리콜 조직"));
        customer = customerRepository.save(Customer.create(organization, "C001", "가나마트", null));
        product = saveProduct(organization);
        lotA = saveLot(product, "LOT-A");
        lotB = saveLot(product, "LOT-B");
        userId = userRepository.save(User.builder()
                .loginId("lot-recall-" + organization.getId())
                .encodedPassword("test-hash")
                .name("리콜 테스트")
                .organization(organization)
                .build()).getId();
        login(organization.getId(), "ROLE_ORG_ADMIN");
    }

    // ---------- 등록·해제·목록 ----------

    @Test
    void 등록하면_이미_나간_출고처와_수량이_함께_나온다() throws Exception {
        stock(1, lotA, 30, 10);
        ship(newOrder(), 10);

        register(lotA)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.recall.lotId").value(lotA))
                .andExpect(jsonPath("$.data.recall.reason").value("세균 검출"))
                .andExpect(jsonPath("$.data.recall.active").value(true))
                .andExpect(jsonPath("$.data.shipments.length()").value(1))
                .andExpect(jsonPath("$.data.shipments[0].customerName").value("가나마트"))
                .andExpect(jsonPath("$.data.shipments[0].quantity").value(10));
    }

    @Test
    void 나간_적_없는_LOT를_등록하면_출고처는_빈_목록이다() throws Exception {
        register(lotA)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.shipments.length()").value(0));
    }

    @Test
    void 리콜_중인_LOT를_또_등록하면_409다() throws Exception {
        register(lotA).andExpect(status().isCreated());

        register(lotA).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE_REQUEST"));
    }

    @Test
    void 해제한_LOT는_다시_등록할_수_있다() throws Exception {
        release(recall(lotA)).andExpect(status().isOk()).andExpect(jsonPath("$.data.active").value(false));

        register(lotA).andExpect(status().isCreated());
    }

    @Test
    void 이미_해제한_리콜을_또_해제하면_409다() throws Exception {
        Long recallId = recall(lotA);
        release(recallId).andExpect(status().isOk());

        release(recallId).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    @Test
    void 목록에는_리콜_중인_것만_나온다() throws Exception {
        release(recall(lotA));
        recall(lotB);

        mockMvc.perform(get(RECALLS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].lotId").value(lotB))
                .andExpect(jsonPath("$.data[0].lotNumber").isNotEmpty());
    }

    @Test
    void 사유가_비었거나_255자를_넘으면_400이다() throws Exception {
        register(lotA, " ").andExpect(status().isBadRequest());
        register(lotA, "가".repeat(256)).andExpect(status().isBadRequest());
    }

    @Test
    void 사유가_255자여도_등록된다() throws Exception {
        register(lotA, "가".repeat(255)).andExpect(status().isCreated());
    }

    // ---------- 할당 ----------

    @Test
    void 리콜_LOT는_건너뛰고_다음_LOT로_할당한다() throws Exception {
        stock(1, lotA, 30, 10);
        stock(2, lotB, 60, 10);
        recall(lotA);
        Long orderId = newOrder();

        allocate(orderId);

        assertThat(allocatedLots(orderId)).containsExactly(lotB);
        assertThat(allocationStock.balance(1).getAvailable()).isEqualTo(10);
        assertThat(allocationStock.balance(1).getAllocated()).isZero();
    }

    @Test
    void 리콜_LOT밖에_없으면_재고_대기가_된다() throws Exception {
        stock(1, lotA, 30, 10);
        recall(lotA);
        Long orderId = newOrder();

        allocate(orderId);

        assertThat(allocatedLots(orderId)).isEmpty();
        assertThat(orderStatus(orderId)).isEqualTo(OutboundStatus.WAITING_STOCK);
    }

    @Test
    void 리콜을_풀면_다시_할당_대상이_된다() throws Exception {
        stock(1, lotA, 30, 10);
        stock(2, lotB, 60, 10);
        release(recall(lotA));
        Long orderId = newOrder();

        allocate(orderId);

        assertThat(allocatedLots(orderId)).containsExactly(lotA);
    }

    // ---------- 출고 확정 ----------

    @Test
    void 할당_후_리콜된_LOT는_출고_확정할_수_없다() throws Exception {
        stock(1, lotA, 30, 10);
        Long orderId = newOrder();
        inspectedOrder(orderId, 10);
        recall(lotA);

        confirm(orderId).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATE"));

        assertThat(shipmentStock.shipCalls()).isEmpty();
        assertThat(orderStatus(orderId)).isEqualTo(OutboundStatus.INSPECTING);
    }

    @Test
    void 리콜로_막힌_요청은_해제하고_재할당하면_다른_LOT로_나간다() throws Exception {
        stock(1, lotA, 30, 10);
        stock(2, lotB, 60, 10);
        Long orderId = newOrder();
        inspectedOrder(orderId, 10);
        recall(lotA);

        mockMvc.perform(post(ORDER + "/release", orderId)).andExpect(status().isOk());
        ship(orderId, 10);

        assertThat(shipmentStock.shipCalls()).extracting(FakeShipmentStockPort.ShipCall::inventoryBalanceId)
                .containsExactly(2L);
        assertThat(orderStatus(orderId)).isEqualTo(OutboundStatus.SHIPPED);
    }

    @Test
    void 해제로_피킹_작업이_삭제돼도_피킹_이력은_남는다() throws Exception {
        stock(1, lotA, 30, 10);
        Long orderId = newOrder();
        allocate(orderId);
        PickingTask task = pickingRepository.findByOutboundOrderId(orderId).orElseThrow();
        Long lineId = new ArrayList<>(task.getLines()).getFirst().getId();
        String picked = "{\"lines\":[{\"pickingLineId\":" + lineId + ",\"quantity\":10}]}";
        User otherWorker = userRepository.save(User.builder()
                .loginId("lot-recall-other-" + organization.getId())
                .encodedPassword("test-hash")
                .name("다른 작업자")
                .organization(organization)
                .build());
        userRoleRepository.save(new UserRole(otherWorker, roleRepository.findByRoleCode(RoleCode.OUTBOUND_STAFF)));
        Long otherWorkerId = otherWorker.getId();
        // 담당자를 넘긴 뒤에도 완료할 수 있는 조직 관리자
        userRoleRepository.save(new UserRole(userRepository.findById(userId).orElseThrow(),
                roleRepository.findByRoleCode(RoleCode.ORG_ADMIN)));

        // 피킹 로그 네 종류를 모두 남긴 뒤 리콜로 해제
        mockMvc.perform(post(TASK + "/start", task.getId())).andExpect(status().isOk());
        mockMvc.perform(patch(TASK + "/assignee", task.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\":" + otherWorkerId + "}"))
                .andExpect(status().isOk());
        mockMvc.perform(post(TASK + "/complete", task.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(picked))
                .andExpect(status().isOk());
        mockMvc.perform(post(ORDER + "/inspection", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"FAILED\",\"reason\":\"수량 불일치\",\"hold\":true}"))
                .andExpect(status().isCreated());
        mockMvc.perform(post(TASK + "/resume", task.getId())).andExpect(status().isOk());
        mockMvc.perform(post(TASK + "/start", task.getId())).andExpect(status().isOk());
        mockMvc.perform(post(TASK + "/complete", task.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(picked))
                .andExpect(status().isOk());
        mockMvc.perform(post(ORDER + "/inspection", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"PASSED\"}"))
                .andExpect(status().isCreated());
        recall(lotA);
        mockMvc.perform(post(ORDER + "/release", orderId)).andExpect(status().isOk());

        assertThat(pickingRepository.findByOutboundOrderId(orderId)).isEmpty();
        mockMvc.perform(get(ORDER + "/history", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].action").value(org.hamcrest.Matchers.hasItems(
                        "PICKING_STARTED", "PICKING_REASSIGNED", "PICKING_COMPLETED", "PICKING_RESUMED")))
                .andExpect(jsonPath("$.data[?(@.action =~ /PICKING_.*/)].summary").value(
                        org.hamcrest.Matchers.everyItem(
                                org.hamcrest.Matchers.startsWith("작업 " + task.getId() + " "))));
    }

    @Test
    void 리콜이_없는_검수_중_요청은_해제할_수_없다() throws Exception {
        stock(1, lotA, 30, 10);
        Long orderId = newOrder();
        inspectedOrder(orderId, 10);
        recall(lotB);

        mockMvc.perform(post(ORDER + "/release", orderId)).andExpect(status().isConflict());
    }

    @Test
    void 리콜_LOT에서_하나도_피킹하지_않았으면_확정된다() throws Exception {
        stock(1, lotA, 30, 6);
        stock(2, lotB, 60, 4);
        Long orderId = newOrder();
        inspectedOrder(orderId, 6, 0);
        recall(lotB);

        confirm(orderId).andExpect(status().isOk());
    }

    @Test
    void 여러_LOT_중_하나만_리콜이어도_확정할_수_없다() throws Exception {
        stock(1, lotA, 30, 6);
        stock(2, lotB, 60, 4);
        Long orderId = newOrder();
        inspectedOrder(orderId, 6, 4);
        recall(lotB);

        confirm(orderId).andExpect(status().isConflict());
        assertThat(shipmentStock.shipCalls()).isEmpty();
    }

    @Test
    void 막힌_요청도_리콜을_풀면_확정된다() throws Exception {
        stock(1, lotA, 30, 10);
        Long orderId = newOrder();
        inspectedOrder(orderId, 10);
        Long recallId = recall(lotA);
        release(recallId).andExpect(status().isOk());

        confirm(orderId).andExpect(status().isOk());
    }

    // ---------- 피킹 차단 ----------

    @Test
    void 리콜_LOT가_할당된_작업은_피킹을_시작할_수_없다() throws Exception {
        stock(1, lotA, 30, 10);
        Long orderId = newOrder();
        allocate(orderId);
        PickingTask task = pickingTask(orderId);
        recall(lotA);

        mockMvc.perform(post(TASK + "/start", task.getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"))
                .andExpect(jsonPath("$.message").value("리콜된 LOT가 있습니다. 할당을 해제하고 다시 할당해 주세요."));

        assertThat(task.getStatus()).isEqualTo(PickingStatus.PENDING);
        assertThat(orderStatus(orderId)).isEqualTo(OutboundStatus.ALLOCATED);
    }

    @Test
    void 피킹_중_리콜된_LOT를_담으면_완료할_수_없다() throws Exception {
        stock(1, lotA, 30, 10);
        Long orderId = newOrder();
        PickingTask task = startedTask(orderId);
        recall(lotA);

        complete(task, 10)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"))
                .andExpect(jsonPath("$.message").value("리콜된 LOT는 담지 말고 수량 0과 사유를 입력해 주세요."));

        assertThat(orderStatus(orderId)).isEqualTo(OutboundStatus.PICKING);
    }

    @Test
    void 피킹_중_리콜된_LOT를_0개로_입력하면_완료된다() throws Exception {
        stock(1, lotA, 30, 6);
        stock(2, lotB, 60, 4);
        Long orderId = newOrder();
        PickingTask task = startedTask(orderId);
        recall(lotB);

        complete(task, 6, 0).andExpect(status().isOk());

        assertThat(orderStatus(orderId)).isEqualTo(OutboundStatus.INSPECTING);
    }

    @Test
    void 검수_불합격_뒤_리콜되면_할당을_해제하고_다른_LOT로_다시_할당한다() throws Exception {
        Long orderId = failedOrder(false);
        stock(2, lotB, 60, 10);
        recall(lotA);

        mockMvc.perform(post(TASK + "/start", pickingTask(orderId).getId())).andExpect(status().isConflict());
        releaseAllocation(orderId).andExpect(status().isOk());

        assertThat(orderStatus(orderId)).isEqualTo(OutboundStatus.REQUESTED);
        allocate(orderId);
        assertThat(allocatedLots(orderId)).containsExactly(lotB);
        assertThat(orderStatus(orderId)).isEqualTo(OutboundStatus.ALLOCATED);
    }

    @Test
    void 불합격_보류_중에_리콜돼도_할당을_해제할_수_있다() throws Exception {
        Long orderId = failedOrder(true);
        assertThat(pickingTask(orderId).getStatus()).isEqualTo(PickingStatus.ON_HOLD);
        recall(lotA);

        releaseAllocation(orderId).andExpect(status().isOk());

        assertThat(allocatedLots(orderId)).isEmpty();
        assertThat(pickingRepository.findByOutboundOrderId(orderId)).isEmpty();
    }

    @Test
    void 재피킹_대기_중이어도_리콜이_아니면_할당을_해제할_수_없다() throws Exception {
        Long orderId = failedOrder(false);

        releaseAllocation(orderId).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATE"));

        assertThat(allocatedLots(orderId)).containsExactly(lotA);
    }

    @Test
    void 재피킹을_시작한_뒤에는_리콜돼도_할당을_해제할_수_없다() throws Exception {
        Long orderId = failedOrder(false);
        mockMvc.perform(post(TASK + "/start", pickingTask(orderId).getId())).andExpect(status().isOk());
        recall(lotA);

        releaseAllocation(orderId).andExpect(status().isConflict());

        assertThat(orderStatus(orderId)).isEqualTo(OutboundStatus.PICKING);
    }

    @Test
    void 묶음_시작은_리콜된_작업과_LOT를_알려주고_모두_대기로_둔다() throws Exception {
        stock(1, lotA, 30, 10);
        stock(2, lotB, 60, 10);
        Long recalledOrder = newOrder();
        Long normalOrder = newOrder();
        allocate(recalledOrder);
        allocate(normalOrder);
        Long recalledTask = pickingTask(recalledOrder).getId();
        Long normalTask = pickingTask(normalOrder).getId();
        mockMvc.perform(post("/api/picking-waves").contentType(MediaType.APPLICATION_JSON)
                .content("{\"taskIds\":[" + recalledTask + "," + normalTask + "]}")).andExpect(status().isCreated());
        recall(lotA);

        mockMvc.perform(post("/api/picking-waves/{id}/start", pickingTask(normalOrder).getWave().getId()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("리콜된 LOT가 있습니다: 작업 " + recalledTask + "(LOT LOT-" + lotA
                        + "). 묶음에서 빼고 할당을 해제한 뒤 다시 할당해 주세요."));

        assertThat(pickingTask(recalledOrder).getStatus()).isEqualTo(PickingStatus.PENDING);
        assertThat(pickingTask(normalOrder).getStatus()).isEqualTo(PickingStatus.PENDING);
    }

    // ---------- 권한·조직·감사 ----------

    @Test
    void 출고_담당은_등록할_수_없다() throws Exception {
        login(organization.getId(), "ROLE_OUTBOUND_STAFF");

        register(lotA).andExpect(status().isForbidden());
    }

    @Test
    void 출고_담당은_해제할_수_없다() throws Exception {
        Long recallId = recall(lotA);
        login(organization.getId(), "ROLE_OUTBOUND_STAFF");

        release(recallId).andExpect(status().isForbidden());
    }

    @Test
    void 관리자가_아니어도_목록은_조회할_수_있다() throws Exception {
        login(organization.getId(), "ROLE_OUTBOUND_STAFF");

        mockMvc.perform(get(RECALLS)).andExpect(status().isOk());
    }

    @Test
    void 로그인하지_않으면_401이다() throws Exception {
        TestSecurityContextHolder.clearContext();

        mockMvc.perform(get(RECALLS)).andExpect(status().isUnauthorized());
        register(lotA).andExpect(status().isUnauthorized());
    }

    @Test
    void 없는_LOT와_다른_조직의_LOT는_등록_시_404다() throws Exception {
        Organization other = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));
        Long otherLot = saveLot(saveProduct(other), "LOT-OTHER");

        register(999999L).andExpect(status().isNotFound());
        register(otherLot).andExpect(status().isNotFound());
    }

    @Test
    void 다른_조직의_리콜은_해제할_수_없고_목록에도_없다() throws Exception {
        Long recallId = recall(lotA);
        Organization other = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));
        login(other.getId(), "ROLE_ORG_ADMIN");

        release(recallId).andExpect(status().isNotFound());
        mockMvc.perform(get(RECALLS)).andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void 등록과_해제는_감사_로그를_남긴다() throws Exception {
        release(recall(lotA)).andExpect(status().isOk());

        List<String> actions = auditLogRepository.searchByOrganization(organization.getId(), Pageable.unpaged())
                .stream().map(AuditLog::getAction).toList();
        assertThat(actions).containsExactlyInAnyOrder("LOT_RECALL_REGISTERED", "LOT_RECALL_RELEASED");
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

    private Long newOrder() {
        OutboundOrder order = OutboundOrder.create(organization, customer, REQUESTED_AT);
        order.addLine(product, 10);
        return outboundOrderRepository.save(order).getId();
    }

    private void allocate(Long orderId) throws Exception {
        mockMvc.perform(post(ORDER + "/allocate", orderId)).andExpect(status().isOk());
    }

    private List<Long> allocatedLots(Long orderId) {
        return allocationRepository.findByOutboundOrderIdAndAllocationStatus(orderId, AllocationStatus.ALLOCATED)
                .stream().map(Allocation::getInventoryLotId).toList();
    }

    private OutboundStatus orderStatus(Long orderId) {
        return outboundOrderRepository.findById(orderId).orElseThrow().getStatus();
    }

    // 할당 → 피킹(라인 순서대로 quantities만큼) → 검수 합격
    private void inspectedOrder(Long orderId, int... quantities) throws Exception {
        PickingTask task = startedTask(orderId);
        complete(task, quantities).andExpect(status().isOk());
        mockMvc.perform(post(ORDER + "/inspection", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"PASSED\"}"))
                .andExpect(status().isCreated());
    }

    // LOT-A 10개를 피킹한 뒤 검수 불합격
    private Long failedOrder(boolean hold) throws Exception {
        stock(1, lotA, 30, 10);
        Long orderId = newOrder();
        complete(startedTask(orderId), 10).andExpect(status().isOk());
        mockMvc.perform(post(ORDER + "/inspection", orderId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"result\":\"FAILED\",\"reason\":\"포장 파손\",\"hold\":" + hold + "}"))
                .andExpect(status().isCreated());
        return orderId;
    }

    private ResultActions releaseAllocation(Long orderId) throws Exception {
        return mockMvc.perform(post(ORDER + "/release", orderId));
    }

    private PickingTask pickingTask(Long orderId) {
        return pickingRepository.findByOutboundOrderId(orderId).orElseThrow();
    }

    // 할당 → 피킹 시작
    private PickingTask startedTask(Long orderId) throws Exception {
        allocate(orderId);
        PickingTask task = pickingTask(orderId);
        mockMvc.perform(post(TASK + "/start", task.getId())).andExpect(status().isOk());
        return task;
    }

    // 라인 순서대로 quantities만큼 완료 요청
    private ResultActions complete(PickingTask task, int... quantities) throws Exception {
        List<PickingLine> lines = new ArrayList<>(task.getLines());
        String body = IntStream.range(0, quantities.length)
                .mapToObj(i -> "{\"pickingLineId\":" + lines.get(i).getId() + ",\"quantity\":" + quantities[i]
                        + ",\"shortReason\":\"위치에 없음\"}")
                .collect(Collectors.joining(",", "{\"lines\":[", "]}"));
        return mockMvc.perform(post(TASK + "/complete", task.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private ResultActions confirm(Long orderId) throws Exception {
        return mockMvc.perform(post(ORDER + "/confirm", orderId));
    }

    private void ship(Long orderId, int... quantities) throws Exception {
        inspectedOrder(orderId, quantities);
        confirm(orderId).andExpect(status().isOk());
    }

    private void login(Long organizationId, String role) {
        JwtPrincipal principal = new JwtPrincipal(userId, organizationId, "lot-recall-tester",
                List.of(new SimpleGrantedAuthority(role)));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    // ---------- 리콜 요청 ----------

    private ResultActions register(Long lotId) throws Exception {
        return register(lotId, "세균 검출");
    }

    private ResultActions register(Long lotId, String reason) throws Exception {
        return mockMvc.perform(post(RECALLS)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"lotId\":" + lotId + ",\"reason\":\"" + reason + "\"}"));
    }

    // 등록하고 리콜 id를 돌려준다
    private Long recall(Long lotId) throws Exception {
        register(lotId).andExpect(status().isCreated());
        return lotRecallRepository.findActive(organization.getId()).stream()
                .filter(recall -> recall.getInventoryLot().getId().equals(lotId))
                .findFirst().orElseThrow().getId();
    }

    private ResultActions release(Long recallId) throws Exception {
        return mockMvc.perform(post(RECALLS + "/{id}/release", recallId));
    }

    @Test
    void 등록_응답은_아직_나가지_않은_출고_요청과_수량을_출고일_순으로_알려준다() throws Exception {
        stock(1, lotA, 30, 10);
        ship(newOrder(), 10);
        stock(2, lotA, 30, 6);
        stock(3, lotA, 30, 14);
        OutboundOrder later = OutboundOrder.create(organization, customer, REQUESTED_AT.plusDays(1));
        later.addLine(product, 10);
        Long laterId = outboundOrderRepository.save(later).getId();
        Long soonerId = newOrder();
        allocate(laterId);
        allocate(soonerId);

        register(lotA)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.shipments.length()").value(1))
                .andExpect(jsonPath("$.data.pendingOrders.length()").value(2))
                .andExpect(jsonPath("$.data.pendingOrders[0].outboundOrderId").value(soonerId))
                .andExpect(jsonPath("$.data.pendingOrders[0].customerName").value("가나마트"))
                .andExpect(jsonPath("$.data.pendingOrders[0].status").value("ALLOCATED"))
                .andExpect(jsonPath("$.data.pendingOrders[0].quantity").value(10))
                .andExpect(jsonPath("$.data.pendingOrders[1].outboundOrderId").value(laterId))
                .andExpect(jsonPath("$.data.pendingOrders[1].quantity").value(10));
    }
}
