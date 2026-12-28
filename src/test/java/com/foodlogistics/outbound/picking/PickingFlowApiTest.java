package com.foodlogistics.outbound.picking;

import com.foodlogistics.common.DisableForeignKeys;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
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
import com.foodlogistics.outbound.allocation.AllocationTestConfig;
import com.foodlogistics.outbound.allocation.FakeAllocationStockPort;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundPriority;
import com.foodlogistics.outbound.shippingInspection.ShippingInspectionRepository;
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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 할당 → 피킹 → 출고 검수 흐름을 HTTP 수준에서 확인한다. (#9)
// 동시 시작은 PickingServiceConcurrencyTest가 확인한다.
@SpringBootTest
@AutoConfigureMockMvc
@Import(AllocationTestConfig.class)
@Transactional
@DisableForeignKeys
class PickingFlowApiTest {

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
    RoleRepository roleRepository;

    @Autowired
    UserRoleRepository userRoleRepository;

    @Autowired
    PickingRepository pickingRepository;

    @Autowired
    ShippingInspectionRepository shippingInspectionRepository;

    @Autowired
    FakeAllocationStockPort stock;

    // 운영 코드와 같은 업무 시계
    @Autowired
    Clock outboundClock;

    private Organization organization;
    private Long userId;
    private Long orderId;

    @BeforeEach
    void setUp() {
        stock.reset();
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "피킹 API 조직"));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-TEST").name("테스트 상품").storageType(StorageType.CHILLED).build());
        Customer customer = customerRepository.save(Customer.create(organization, "C001", "테스트 출고처", null));
        OutboundOrder order = OutboundOrder.create(organization, customer, REQUESTED_AT);
        order.addLine(product, 10);
        orderId = outboundOrderRepository.save(order).getId();
        userId = userRepository.save(User.builder()
                .loginId("picking-api-" + organization.getId())
                .encodedPassword("test-hash")
                .name("피킹 테스트")
                .organization(organization)
                .build()).getId();
        login(organization.getId(), "ROLE_OUTBOUND_STAFF");
    }

    // ---------- 작업 생성·해제 ----------

    @Test
    void 우선순위로_작업_목록을_거른다() throws Exception {
        allocateTwoLots();

        mockMvc.perform(get("/api/picking-tasks").param("priority", "NORMAL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1));
        mockMvc.perform(get("/api/picking-tasks").param("priority", "HIGH"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void 전부_할당되면_LOT별_라인을_가진_대기_작업이_생긴다() throws Exception {
        allocateTwoLots();

        mockMvc.perform(get("/api/picking-tasks").param("outboundOrderId", orderId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].pickingStatus").value("PENDING"))
                .andExpect(jsonPath("$.data.content[0].outboundStatus").value("ALLOCATED"))
                .andExpect(jsonPath("$.data.content[0].lines.length()").value(2))
                .andExpect(jsonPath("$.data.content[0].lines[0].allocatedQuantity").value(6))
                .andExpect(jsonPath("$.data.content[0].lines[1].allocatedQuantity").value(4))
                .andExpect(jsonPath("$.data.content[0].lines[0].expirationDate")
                        .value(REQUESTED_AT.toLocalDate().plusDays(30).toString()));
    }

    @Test
    void 재고가_부족해_부분_할당이면_작업이_생기지_않는다() throws Exception {
        stock.addLot(1, 1, product.getId(), REQUESTED_AT.toLocalDate().plusDays(30), 9);

        mockMvc.perform(post(ORDER + "/allocate", orderId)).andExpect(status().isOk());

        assertThat(pickingRepository.findByOutboundOrderId(orderId)).isEmpty();
    }

    @Test
    void 시작_전에는_할당을_해제할_수_있고_작업도_삭제된다() throws Exception {
        allocateTwoLots();

        mockMvc.perform(post(ORDER + "/release", orderId)).andExpect(status().isOk());

        assertThat(pickingRepository.findByOutboundOrderId(orderId)).isEmpty();
        assertThat(stock.balance(1).getAvailable()).isEqualTo(6);
        assertThat(stock.balance(1).getAllocated()).isZero();
    }

    @Test
    void 시작한_뒤에는_할당_해제가_409이고_재고는_그대로다() throws Exception {
        PickingTask task = allocateTwoLots();
        start(task).andExpect(status().isOk());

        expectInvalidState(mockMvc.perform(post(ORDER + "/release", orderId)));

        assertThat(stock.balance(1).getAllocated()).isEqualTo(6);
        assertThat(stock.balance(2).getAllocated()).isEqualTo(4);
    }

    // ---------- 정상 흐름 ----------

    @Test
    void 시작_완료_합격까지_상태가_바뀌고_재고_수량은_그대로다() throws Exception {
        PickingTask task = allocateTwoLots();

        start(task)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pickingStatus").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.data.outboundStatus").value("PICKING"))
                .andExpect(jsonPath("$.data.assigneeId").value(userId));
        complete(task, line(task, 0, 6, null), line(task, 1, 4, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pickingStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.data.outboundStatus").value("INSPECTING"))
                .andExpect(jsonPath("$.data.lines[0].quantity").value(6));
        expectAllocationStatus("PICKED");

        inspect("PASSED", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.outboundOrderId").value(orderId))
                .andExpect(jsonPath("$.data.result").value("PASSED"))
                .andExpect(jsonPath("$.data.outboundStatus").value("INSPECTING"));

        // 재고 차감은 출고 확정(#10)에서 한다
        assertThat(stock.balance(1).getAllocated()).isEqualTo(6);
        assertThat(stock.balance(2).getAllocated()).isEqualTo(4);
    }

    @Test
    void 진행_이력에_할당과_피킹과_검수가_시각순으로_함께_나온다() throws Exception {
        PickingTask task = allocateTwoLots();
        start(task).andExpect(status().isOk());
        complete(task, line(task, 0, 6, null), line(task, 1, 4, null)).andExpect(status().isOk());
        inspect("PASSED", null).andExpect(status().isCreated());

        mockMvc.perform(get("/api/outbound-orders/{id}/history", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].action").value(org.hamcrest.Matchers.hasItems(
                        "OUTBOUND_ALLOCATED", "PICKING_STARTED", "PICKING_COMPLETED")))
                .andExpect(jsonPath("$.data[0].action").value("OUTBOUND_ALLOCATED"));
    }

    @Test
    void 부족_수량은_사유를_함께_기록한다() throws Exception {
        PickingTask task = startedTask();

        complete(task, line(task, 0, 5, "파손 1개"), line(task, 1, 0, "위치에 없음"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lines[0].quantity").value(5))
                .andExpect(jsonPath("$.data.lines[0].shortReason").value("파손 1개"))
                .andExpect(jsonPath("$.data.lines[1].quantity").value(0));
    }

    @Test
    void 검수_불합격이면_재피킹_상태로_돌아가고_다시_합격할_수_있다() throws Exception {
        PickingTask task = completedTask();

        inspect("FAILED", "수량 불일치")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.reason").value("수량 불일치"))
                .andExpect(jsonPath("$.data.outboundStatus").value("PICKING"));
        mockMvc.perform(get("/api/picking-tasks").param("outboundOrderId", orderId.toString()))
                .andExpect(jsonPath("$.data.content[0].pickingStatus").value("PENDING"))
                .andExpect(jsonPath("$.data.content[0].assigneeId").doesNotExist())
                .andExpect(jsonPath("$.data.content[0].lines[0].quantity").doesNotExist());
        expectAllocationStatus("ALLOCATED");
        // 재피킹 대기 중에도 할당은 해제할 수 없다
        expectInvalidState(mockMvc.perform(post(ORDER + "/release", orderId)));

        start(task).andExpect(status().isOk());
        complete(task, line(task, 0, 6, null), line(task, 1, 4, null)).andExpect(status().isOk());
        inspect("PASSED", null).andExpect(status().isCreated());
    }

    @Test
    void 검수하면_검수_시각이_기록된다() throws Exception {
        completedTask();
        LocalDateTime before = LocalDateTime.now(outboundClock).minusMinutes(1);

        inspect("FAILED", "수량 불일치").andExpect(status().isCreated());

        LocalDateTime inspectedAt = shippingInspectionRepository
                .findTopByOutboundOrderIdOrderByIdDesc(orderId).orElseThrow().getInspectedAt();
        assertThat(inspectedAt).isNotNull().isAfter(before).isBefore(LocalDateTime.now(outboundClock).plusMinutes(1));
    }

    @Test
    void 검수_불합격_사유는_공백을_지워_합산하고_건수순으로_나온다() throws Exception {
        PickingTask task = completedTask();
        inspect("FAILED", "수량 불일치").andExpect(status().isCreated());
        start(task).andExpect(status().isOk());
        complete(task, line(task, 0, 6, null), line(task, 1, 4, null)).andExpect(status().isOk());
        inspect("FAILED", " 수량 불일치 ").andExpect(status().isCreated());
        start(task).andExpect(status().isOk());
        complete(task, line(task, 0, 6, null), line(task, 1, 4, null)).andExpect(status().isOk());
        inspect("FAILED", "LOT 불일치").andExpect(status().isCreated());
        start(task).andExpect(status().isOk());
        complete(task, line(task, 0, 6, null), line(task, 1, 4, null)).andExpect(status().isOk());
        inspect("PASSED", null).andExpect(status().isCreated());

        mockMvc.perform(get("/api/shipping-inspections/fail-reasons"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].reason").value("수량 불일치"))
                .andExpect(jsonPath("$.data[0].count").value(2))
                .andExpect(jsonPath("$.data[1].reason").value("LOT 불일치"))
                .andExpect(jsonPath("$.data[1].count").value(1));
    }

    @Test
    void 검수_불합격_사유_통계는_기간_밖과_다른_조직을_제외한다() throws Exception {
        completedTask();
        inspect("FAILED", "수량 불일치").andExpect(status().isCreated());
        LocalDate date = LocalDate.now(outboundClock);
        String today = date.toString();
        String yesterday = date.minusDays(1).toString();
        String tomorrow = date.plusDays(1).toString();

        mockMvc.perform(get("/api/shipping-inspections/fail-reasons").param("from", today).param("to", today))
                .andExpect(jsonPath("$.data.length()").value(1));
        mockMvc.perform(get("/api/shipping-inspections/fail-reasons").param("to", yesterday))
                .andExpect(jsonPath("$.data.length()").value(0));
        mockMvc.perform(get("/api/shipping-inspections/fail-reasons").param("from", tomorrow))
                .andExpect(jsonPath("$.data.length()").value(0));
        expectValidationFailed(mockMvc.perform(get("/api/shipping-inspections/fail-reasons")
                .param("from", tomorrow).param("to", today)));

        login(organization.getId() + 1000, "ROLE_OUTBOUND_STAFF");
        mockMvc.perform(get("/api/shipping-inspections/fail-reasons"))
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void 검수_불합격_사유_통계는_출고_담당자와_관리자만_볼_수_있다() throws Exception {
        login(organization.getId(), "ROLE_INBOUND_STAFF");
        expectForbidden(mockMvc.perform(get("/api/shipping-inspections/fail-reasons")));
        login(organization.getId(), "ROLE_ORG_ADMIN");
        mockMvc.perform(get("/api/shipping-inspections/fail-reasons")).andExpect(status().isOk());
    }

    // ---------- 순서 위반 ----------

    @Test
    void 시작_전_완료와_피킹_전_검수는_409다() throws Exception {
        PickingTask task = allocateTwoLots();

        expectInvalidState(complete(task, line(task, 0, 6, null), line(task, 1, 4, null)));
        expectInvalidState(inspect("PASSED", null));
    }

    @Test
    void 중복_시작과_중복_완료는_409다() throws Exception {
        PickingTask task = startedTask();
        expectInvalidState(start(task));

        complete(task, line(task, 0, 6, null), line(task, 1, 4, null)).andExpect(status().isOk());
        expectInvalidState(complete(task, line(task, 0, 6, null), line(task, 1, 4, null)));
    }

    @Test
    void 합격한_출고_요청을_다시_합격으로_검수하면_409다() throws Exception {
        completedTask();
        inspect("PASSED", null).andExpect(status().isCreated());

        expectInvalidState(inspect("PASSED", null));
        assertThat(shippingInspectionRepository.findAll()).filteredOn(
                inspection -> inspection.getOutboundOrder().getId().equals(orderId)).hasSize(1);
    }

    @Test
    void 합격을_불합격으로_정정하면_확정이_막히고_다시_피킹해_합격할_수_있다() throws Exception {
        PickingTask task = completedTask();
        inspect("PASSED", null).andExpect(status().isCreated());

        inspect("FAILED", "합격을 잘못 누름")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.outboundStatus").value("PICKING"));

        expectInvalidState(mockMvc.perform(post(ORDER + "/confirm", orderId)));
        expectAllocationStatus("ALLOCATED");
        assertThat(stock.balance(1).getAllocated()).isEqualTo(6);
        assertThat(stock.balance(2).getAllocated()).isEqualTo(4);

        start(task).andExpect(status().isOk());
        complete(task, line(task, 0, 6, null), line(task, 1, 4, null)).andExpect(status().isOk());
        // 정정 전 합격으로는 확정 불가
        expectInvalidState(mockMvc.perform(post(ORDER + "/confirm", orderId)));
        inspect("PASSED", null).andExpect(status().isCreated());
    }

    @Test
    void 합격을_정정할_때도_사유가_필요하고_보류할_수_있다() throws Exception {
        PickingTask task = completedTask();
        inspect("PASSED", null).andExpect(status().isCreated());

        expectValidationFailed(inspect("FAILED", " "));
        hold("FAILED").andExpect(status().isCreated());
        expectInvalidState(start(task));
    }

    // ---------- 입력 검증 ----------

    @Test
    void 할당_수량보다_많거나_음수면_400이다() throws Exception {
        PickingTask task = startedTask();

        expectValidationFailed(complete(task, line(task, 0, 7, null), line(task, 1, 4, null)));
        expectValidationFailed(complete(task, line(task, 0, -1, "음수"), line(task, 1, 4, null)));
    }

    @Test
    void 부족한데_사유가_없거나_공백이면_400이다() throws Exception {
        PickingTask task = startedTask();

        expectValidationFailed(complete(task, line(task, 0, 5, null), line(task, 1, 4, null)));
        expectValidationFailed(complete(task, line(task, 0, 5, "  "), line(task, 1, 4, null)));
    }

    @Test
    void 라인이_빠지거나_중복되거나_남의_라인이면_400이다() throws Exception {
        PickingTask task = startedTask();

        expectValidationFailed(complete(task, line(task, 0, 6, null)));
        expectValidationFailed(complete(task, line(task, 0, 6, null), line(task, 0, 6, null)));
        expectValidationFailed(complete(task, line(task, 0, 6, null), lineJson(999999L, 4, null)));
        expectValidationFailed(complete(task));
    }

    @Test
    void 불합격_사유가_없거나_결과가_없으면_400이다() throws Exception {
        completedTask();

        expectValidationFailed(inspect("FAILED", null));
        expectValidationFailed(inspect("FAILED", " "));
        expectValidationFailed(mockMvc.perform(post(ORDER + "/inspection", orderId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}")));
    }

    // ---------- 보류 ----------

    @Test
    void 불합격_보류면_해제하기_전까지_시작할_수_없다() throws Exception {
        PickingTask task = completedTask();

        hold("FAILED").andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.outboundStatus").value("PICKING"));
        mockMvc.perform(get("/api/picking-tasks").param("status", "ON_HOLD"))
                .andExpect(jsonPath("$.data.content[0].pickingStatus").value("ON_HOLD"));
        expectAllocationStatus("ALLOCATED");
        expectInvalidState(start(task));
        expectInvalidState(mockMvc.perform(post(ORDER + "/release", orderId)));

        mockMvc.perform(post(TASK + "/resume", task.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pickingStatus").value("PENDING"));
        start(task).andExpect(status().isOk());
    }

    @Test
    void 합격에_보류를_선택하면_400이다() throws Exception {
        completedTask();

        expectValidationFailed(hold("PASSED"));
        inspect("PASSED", null).andExpect(status().isCreated());
    }

    @Test
    void 보류가_아닌_작업의_해제는_409이고_다른_역할은_403이다() throws Exception {
        PickingTask task = allocateTwoLots();

        expectInvalidState(mockMvc.perform(post(TASK + "/resume", task.getId())));
        login(organization.getId(), "ROLE_INBOUND_STAFF");
        mockMvc.perform(post(TASK + "/resume", task.getId())).andExpect(status().isForbidden());
    }

    private ResultActions hold(String result) throws Exception {
        return mockMvc.perform(post(ORDER + "/inspection", orderId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"result\":\"" + result + "\",\"reason\":\"재고 확인\",\"hold\":true}"));
    }

    // ---------- 권한·조직 ----------

    @Test
    void 다른_담당_역할은_조회만_되고_변경은_403이다() throws Exception {
        PickingTask task = allocateTwoLots();
        login(organization.getId(), "ROLE_INBOUND_STAFF");

        mockMvc.perform(get("/api/picking-tasks")).andExpect(status().isOk());
        expectForbidden(start(task));
        expectForbidden(complete(task, line(task, 0, 6, null), line(task, 1, 4, null)));
        expectForbidden(inspect("PASSED", null));
    }

    @Test
    void 다른_조직에는_작업이_보이지_않고_변경은_404다() throws Exception {
        PickingTask task = allocateTwoLots();
        login(organization.getId() + 1000, "ROLE_OUTBOUND_STAFF");

        mockMvc.perform(get("/api/picking-tasks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
        expectNotFound(start(task));
        expectNotFound(complete(task, line(task, 0, 6, null), line(task, 1, 4, null)));
        expectNotFound(inspect("PASSED", null));
    }

    // ---------- 보관 위치 순서 ----------

    @Test
    void 피킹_라인에_LOT_번호가_함께_내려온다() throws Exception {
        allocateTwoLots();

        mockMvc.perform(get("/api/picking-tasks").param("outboundOrderId", orderId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].lines[0].lotNumber").value(org.hamcrest.Matchers.startsWith("LOT-")))
                .andExpect(jsonPath("$.data.content[0].lines[1].lotNumber").value(org.hamcrest.Matchers.startsWith("LOT-")));
    }

    @Test
    void 피킹_라인은_위치_코드순으로_정렬되고_순서가_1부터_매겨진다() throws Exception {
        // 라인 저장 순서는 balance 1, 2 이지만 위치 코드는 반대로 준다
        stock.locationCode(1, "B-01-01");
        stock.locationCode(2, "A-01-01");
        allocateTwoLots();

        mockMvc.perform(get("/api/picking-tasks").param("outboundOrderId", orderId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].lines[0].locationCode").value("A-01-01"))
                .andExpect(jsonPath("$.data.content[0].lines[0].inventoryBalanceId").value(2))
                .andExpect(jsonPath("$.data.content[0].lines[0].pickSequence").value(1))
                .andExpect(jsonPath("$.data.content[0].lines[1].locationCode").value("B-01-01"))
                .andExpect(jsonPath("$.data.content[0].lines[1].inventoryBalanceId").value(1))
                .andExpect(jsonPath("$.data.content[0].lines[1].pickSequence").value(2));
    }

    @Test
    void 위치_코드가_없는_라인은_맨_뒤로_간다() throws Exception {
        // balance 1(먼저 저장된 라인)은 위치 코드가 없고, balance 2만 있다
        stock.locationCode(2, "A-01-01");
        allocateTwoLots();

        mockMvc.perform(get("/api/picking-tasks").param("outboundOrderId", orderId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].lines[0].inventoryBalanceId").value(2))
                .andExpect(jsonPath("$.data.content[0].lines[0].locationCode").value("A-01-01"))
                .andExpect(jsonPath("$.data.content[0].lines[1].inventoryBalanceId").value(1))
                .andExpect(jsonPath("$.data.content[0].lines[1].locationCode").isEmpty())
                .andExpect(jsonPath("$.data.content[0].lines[1].pickSequence").value(2));
    }

    @Test
    void 위치_코드가_같으면_유통기한이_빠른_LOT가_먼저_나온다() throws Exception {
        // 상품별로 라인이 만들어지므로 저장 순서는 상품 id 순이다. 먼저 저장되는 라인의 LOT 유통기한이 더 늦다.
        Product second = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-SECOND").name("둘째 상품").storageType(StorageType.CHILLED).build());
        OutboundOrder order = outboundOrderRepository.findById(orderId).orElseThrow();
        order.addLine(second, 5);
        outboundOrderRepository.save(order);
        stock.addLot(1, 1, product.getId(), REQUESTED_AT.toLocalDate().plusDays(60), 10);
        stock.addLot(2, 2, second.getId(), REQUESTED_AT.toLocalDate().plusDays(30), 5);
        stock.locationCode(1, "A-01-01");
        stock.locationCode(2, "A-01-01");
        mockMvc.perform(post(ORDER + "/allocate", orderId)).andExpect(status().isOk());

        mockMvc.perform(get("/api/picking-tasks").param("outboundOrderId", orderId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].lines[0].inventoryBalanceId").value(2))
                .andExpect(jsonPath("$.data.content[0].lines[0].pickSequence").value(1))
                .andExpect(jsonPath("$.data.content[0].lines[1].inventoryBalanceId").value(1))
                .andExpect(jsonPath("$.data.content[0].lines[1].pickSequence").value(2));
    }

    @Test
    void 위치_코드가_모두_없으면_저장_순서를_유지하고_순서가_연속이다() throws Exception {
        allocateTwoLots();

        mockMvc.perform(get("/api/picking-tasks").param("outboundOrderId", orderId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].lines[0].inventoryBalanceId").value(1))
                .andExpect(jsonPath("$.data.content[0].lines[0].pickSequence").value(1))
                .andExpect(jsonPath("$.data.content[0].lines[1].inventoryBalanceId").value(2))
                .andExpect(jsonPath("$.data.content[0].lines[1].pickSequence").value(2));
    }

    @Test
    void 시작과_완료_응답도_같은_위치_순서를_쓴다() throws Exception {
        stock.locationCode(1, "B-01-01");
        stock.locationCode(2, "A-01-01");
        PickingTask task = allocateTwoLots();

        start(task)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lines[0].locationCode").value("A-01-01"))
                .andExpect(jsonPath("$.data.lines[0].pickSequence").value(1));

        // 정렬은 응답에서만 한다: 입력은 저장 순서(line 0=6개, line 1=4개) 그대로 받는다
        complete(task, line(task, 0, 6, null), line(task, 1, 4, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lines[0].locationCode").value("A-01-01"))
                .andExpect(jsonPath("$.data.lines[0].quantity").value(4))
                .andExpect(jsonPath("$.data.lines[1].locationCode").value("B-01-01"))
                .andExpect(jsonPath("$.data.lines[1].quantity").value(6));
    }

    // ---------- 생산성 ----------

    @Test
    void 시작과_완료_시각이_기록되고_재피킹하면_비워진다() throws Exception {
        PickingTask task = allocateTwoLots();
        assertThat(task.getStartedAt()).isNull();
        assertThat(task.getCompletedAt()).isNull();

        start(task).andExpect(status().isOk());
        assertThat(task.getStartedAt()).isNotNull();
        assertThat(task.getCompletedAt()).isNull();

        complete(task, line(task, 0, 6, null), line(task, 1, 4, null)).andExpect(status().isOk());
        assertThat(task.getCompletedAt()).isNotNull();
        assertThat(task.getCompletedAt()).isAfterOrEqualTo(task.getStartedAt());

        inspect("FAILED", "수량 불일치").andExpect(status().isCreated());
        assertThat(task.getStartedAt()).isNull();
        assertThat(task.getCompletedAt()).isNull();
    }

    @Test
    void 작업자별_건수와_평균_시간과_부족_피킹률을_돌려준다() throws Exception {
        PickingTask task = startedTask();
        complete(task, line(task, 0, 5, "파손 1개"), line(task, 1, 4, null)).andExpect(status().isOk());
        recordTimes(task, LocalDateTime.of(2026, 1, 10, 10, 0, 0), LocalDateTime.of(2026, 1, 10, 10, 0, 30));

        mockMvc.perform(get("/api/picking-tasks/productivity"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].assigneeId").value(userId))
                .andExpect(jsonPath("$.data[0].assigneeName").value("피킹 테스트"))
                .andExpect(jsonPath("$.data[0].completedCount").value(1))
                .andExpect(jsonPath("$.data[0].averageSeconds").value(30))
                .andExpect(jsonPath("$.data[0].shortRate").value(0.5));
    }

    @Test
    void 부족한_라인이_없으면_부족_피킹률은_0이다() throws Exception {
        PickingTask task = completedTask();
        recordTimes(task, LocalDateTime.of(2026, 1, 10, 10, 0, 0), LocalDateTime.of(2026, 1, 10, 10, 1, 0));

        mockMvc.perform(get("/api/picking-tasks/productivity"))
                .andExpect(jsonPath("$.data[0].averageSeconds").value(60))
                .andExpect(jsonPath("$.data[0].shortRate").value(0.0));
    }

    @Test
    void 기간은_완료일_기준이고_종료일까지_포함한다() throws Exception {
        PickingTask task = completedTask();
        recordTimes(task, LocalDateTime.of(2026, 1, 10, 23, 0, 0), LocalDateTime.of(2026, 1, 10, 23, 59, 59));

        productivity("2026-01-10", "2026-01-10").andExpect(jsonPath("$.data.length()").value(1));
        productivity("2026-01-01", null).andExpect(jsonPath("$.data.length()").value(1));
        productivity(null, "2026-01-10").andExpect(jsonPath("$.data.length()").value(1));
        productivity("2026-01-11", null).andExpect(jsonPath("$.data.length()").value(0));
        productivity(null, "2026-01-09").andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void 완료되지_않은_작업과_시각이_없는_기존_작업은_집계하지_않는다() throws Exception {
        PickingTask task = startedTask();
        mockMvc.perform(get("/api/picking-tasks/productivity"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        // 시각 컬럼 추가 전에 완료된 작업은 시각이 null이다
        complete(task, line(task, 0, 6, null), line(task, 1, 4, null)).andExpect(status().isOk());
        ReflectionTestUtils.setField(task, "startedAt", null);
        ReflectionTestUtils.setField(task, "completedAt", null);
        mockMvc.perform(get("/api/picking-tasks/productivity"))
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void 시작일이_종료일보다_늦으면_400이다() throws Exception {
        expectValidationFailed(productivity("2026-01-11", "2026-01-10"));
    }

    @Test
    void 생산성_조회는_출고_담당과_관리자만_되고_다른_조직_작업은_집계하지_않는다() throws Exception {
        PickingTask task = completedTask();
        recordTimes(task, LocalDateTime.of(2026, 1, 10, 10, 0, 0), LocalDateTime.of(2026, 1, 10, 10, 0, 30));

        login(organization.getId(), "ROLE_INBOUND_STAFF");
        expectForbidden(productivity(null, null));
        login(organization.getId(), "ROLE_ORG_ADMIN");
        productivity(null, null).andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1));
        login(organization.getId() + 1000, "ROLE_OUTBOUND_STAFF");
        productivity(null, null).andExpect(jsonPath("$.data.length()").value(0));
    }

    private ResultActions productivity(String from, String to) throws Exception {
        var request = get("/api/picking-tasks/productivity");
        if (from != null) {
            request.param("from", from);
        }
        if (to != null) {
            request.param("to", to);
        }
        return mockMvc.perform(request);
    }

    // 실제 시계 대신 값을 고정해 평균 시간을 검증한다
    private void recordTimes(PickingTask task, LocalDateTime startedAt, LocalDateTime completedAt) {
        ReflectionTestUtils.setField(task, "startedAt", startedAt);
        ReflectionTestUtils.setField(task, "completedAt", completedAt);
    }

    // ---------- 출고 우선순위 변경 ----------

    @Test
    void 우선순위를_바꾸면_저장되고_기본값은_중이다() throws Exception {
        assertThat(priorityOf()).isEqualTo(OutboundPriority.NORMAL);

        changePriority("HIGH").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.priority").value("HIGH"));
        assertThat(priorityOf()).isEqualTo(OutboundPriority.HIGH);

        changePriority("LOW").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.priority").value("LOW"));
        assertThat(priorityOf()).isEqualTo(OutboundPriority.LOW);
    }

    @Test
    void 피킹_응답에_출고_요청의_우선순위가_담긴다() throws Exception {
        PickingTask task = allocateTwoLots();
        mockMvc.perform(get("/api/picking-tasks").param("outboundOrderId", orderId.toString()))
                .andExpect(jsonPath("$.data.content[0].priority").value("NORMAL"));

        changePriority("HIGH").andExpect(status().isOk());
        mockMvc.perform(get("/api/picking-tasks").param("outboundOrderId", orderId.toString()))
                .andExpect(jsonPath("$.data.content[0].priority").value("HIGH"));
        start(task).andExpect(status().isOk()).andExpect(jsonPath("$.data.priority").value("HIGH"));
        complete(task, line(task, 0, 6, null), line(task, 1, 4, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.priority").value("HIGH"));
    }

    @Test
    void 할당된_뒤와_피킹_중에도_우선순위를_바꿀_수_있다() throws Exception {
        PickingTask task = allocateTwoLots();
        changePriority("HIGH").andExpect(status().isOk());
        assertThat(priorityOf()).isEqualTo(OutboundPriority.HIGH);

        start(task).andExpect(status().isOk());
        changePriority("LOW").andExpect(status().isOk());
        assertThat(priorityOf()).isEqualTo(OutboundPriority.LOW);
        // 할당은 그대로 유지된다
        expectAllocationStatus("ALLOCATED");
    }

    @Test
    void 취소된_요청의_우선순위는_바꿀_수_없다() throws Exception {
        mockMvc.perform(post(ORDER + "/cancel", orderId)).andExpect(status().isOk());

        expectInvalidState(changePriority("HIGH"));
        assertThat(priorityOf()).isEqualTo(OutboundPriority.NORMAL);
    }

    @Test
    void 우선순위가_없거나_잘못된_값이면_400이다() throws Exception {
        expectValidationFailed(changePriorityRaw("{}"));
        expectValidationFailed(changePriorityRaw("{\"priority\":null}"));
        // 없는 enum 값은 요청 본문을 읽지 못한 오류로 처리된다 (공통 예외 처리)
        changePriorityRaw("{\"priority\":\"URGENT\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        assertThat(priorityOf()).isEqualTo(OutboundPriority.NORMAL);
    }

    @Test
    void 우선순위_변경은_출고_담당과_관리자만_되고_다른_조직은_404다() throws Exception {
        login(organization.getId(), "ROLE_INBOUND_STAFF");
        expectForbidden(changePriority("HIGH"));

        login(organization.getId(), "ROLE_ORG_ADMIN");
        changePriority("HIGH").andExpect(status().isOk());

        login(organization.getId() + 1000, "ROLE_OUTBOUND_STAFF");
        expectNotFound(changePriority("LOW"));
        assertThat(priorityOf()).isEqualTo(OutboundPriority.HIGH);
    }

    private ResultActions changePriority(String priority) throws Exception {
        return changePriorityRaw("{\"priority\":\"" + priority + "\"}");
    }

    private ResultActions changePriorityRaw(String body) throws Exception {
        return mockMvc.perform(patch(ORDER + "/priority", orderId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private OutboundPriority priorityOf() {
        return outboundOrderRepository.findById(orderId).orElseThrow().getPriority();
    }

    // ---------- 우선순위 정렬 ----------

    @Test
    void 피킹_목록은_출고_날짜_긴급_등록_순으로_정렬된다() throws Exception {
        Long soonLow = allocatedOrder(OutboundPriority.LOW, 2, 10);
        Long laterHigh = allocatedOrder(OutboundPriority.HIGH, 9, 20);
        Long sameNormal = allocatedOrder(OutboundPriority.NORMAL, 5, 30);
        Long sameHigh = allocatedOrder(OutboundPriority.HIGH, 5, 40);
        Long sameNormalLater = allocatedOrder(OutboundPriority.NORMAL, 5, 50);

        // 날짜가 긴급보다 먼저
        expectPickingOrder(soonLow, sameHigh, sameNormal, sameNormalLater, laterHigh);
    }

    @Test
    void 같은_날짜면_출고_시각이_늦어도_긴급이_먼저다() throws Exception {
        Long earlyNormal = allocatedOrder(OutboundPriority.NORMAL, 3, 10);
        Long lateHigh = allocatedOrder(OutboundPriority.HIGH, 3, 20);
        OutboundOrder late = outboundOrderRepository.findById(lateHigh).orElseThrow();
        ReflectionTestUtils.setField(late, "requestedDate",
                late.getRequestedDate().toLocalDate().atTime(23, 59));

        expectPickingOrder(lateHigh, earlyNormal);
    }

    @Test
    void 출고일시와_우선순위가_같으면_주문_등록순이다() throws Exception {
        Long first = allocatedOrder(OutboundPriority.NORMAL, 4, 10);
        Long second = allocatedOrder(OutboundPriority.NORMAL, 4, 20);

        expectPickingOrder(first, second);
    }

    @Test
    void 우선순위를_바꾸면_목록_순서가_바뀐다() throws Exception {
        Long first = allocatedOrder(OutboundPriority.NORMAL, 2, 10);
        Long second = allocatedOrder(OutboundPriority.NORMAL, 2, 20);
        expectPickingOrder(first, second);

        orderId = second;
        changePriority("HIGH").andExpect(status().isOk());
        expectPickingOrder(second, first);

        orderId = first;
        changePriority("HIGH").andExpect(status().isOk());
        // 둘 다 상이면 등록 순
        expectPickingOrder(first, second);
    }

    @Test
    void 상태로_걸러도_고정_순서를_따르고_sort를_보내도_바뀌지_않는다() throws Exception {
        Long later = allocatedOrder(OutboundPriority.HIGH, 3, 10);
        Long soon = allocatedOrder(OutboundPriority.LOW, 2, 20);

        mockMvc.perform(get("/api/picking-tasks").param("status", "PENDING").param("sort", "id,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.content[0].outboundOrderId").value(soon))
                .andExpect(jsonPath("$.data.content[1].outboundOrderId").value(later));
    }

    // 목록의 출고 요청 순서가 기대와 같은지 확인한다
    private void expectPickingOrder(Long... orderIds) throws Exception {
        ResultActions actions = mockMvc.perform(get("/api/picking-tasks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(orderIds.length));
        for (int i = 0; i < orderIds.length; i++) {
            actions.andExpect(jsonPath("$.data.content[" + i + "].outboundOrderId").value(orderIds[i]));
        }
    }

    // 우선순위와 납기(오늘부터 며칠 뒤)를 정해 출고 요청을 만들고 전부 할당해 피킹 작업을 만든다
    private Long allocatedOrder(OutboundPriority priority, int daysLater, long stockId) throws Exception {
        Customer customer = customerRepository.save(Customer.create(organization, "P" + stockId, "정렬 출고처 " + stockId, null));
        // 같은 daysLater는 같은 시각
        OutboundOrder order = OutboundOrder.create(organization, customer, REQUESTED_AT.plusDays(daysLater));
        order.addLine(product, 10);
        order.changePriority(priority);
        Long id = outboundOrderRepository.save(order).getId();
        stock.addLot(stockId, stockId, product.getId(), LocalDate.now().plusDays(60), 10);
        mockMvc.perform(post(ORDER + "/allocate", id)).andExpect(status().isOk());
        return id;
    }

    // ---------- 완료 권한 ----------

    @Test
    void 담당자가_아닌_출고_직원은_완료할_수_없다() throws Exception {
        PickingTask task = startedTask();
        handOverTo(task);

        complete(task, line(task, 0, 6, null), line(task, 1, 4, null))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.message").value("담당자를 변경한 뒤 완료해 주세요."));
        assertThat(task.getStatus()).isEqualTo(PickingStatus.IN_PROGRESS);
    }

    @Test
    void 조직_관리자는_담당자_대신_완료할_수_있고_이력에_남는다() throws Exception {
        PickingTask task = startedTask();
        Long assigneeId = handOverTo(task);
        grant(userId, RoleCode.ORG_ADMIN);

        complete(task, line(task, 0, 6, null), line(task, 1, 4, null)).andExpect(status().isOk());

        mockMvc.perform(get(ORDER + "/history", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.action == 'PICKING_COMPLETED')].summary").value(
                        org.hamcrest.Matchers.hasItem(org.hamcrest.Matchers.endsWith(
                                ". 담당자 " + assigneeId + " 대신 완료"))));
    }

    // ---------- 목록의 재고 정보 조회 ----------

    @Test
    void 목록은_작업_수와_상관없이_재고_정보를_한_번만_조회한다() throws Exception {
        allocatedOrder(OutboundPriority.NORMAL, 2, 10);
        allocatedOrder(OutboundPriority.NORMAL, 3, 20);
        int before = stock.locationCodeCalls();

        mockMvc.perform(get("/api/picking-tasks"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].lines[0].lotNumber").value("LOT-10"))
                .andExpect(jsonPath("$.data.content[1].lines[0].lotNumber").value("LOT-20"));

        assertThat(stock.locationCodeCalls() - before).isEqualTo(1);
    }

    // ---------- 준비 ----------

    // 조직 관리자가 다른 출고 직원에게 넘긴 뒤 원래 사용자로 돌아온다
    private Long handOverTo(PickingTask task) throws Exception {
        Long assigneeId = userRepository.save(User.builder()
                .loginId("picking-api-other-" + organization.getId())
                .encodedPassword("test-hash")
                .name("다른 작업자")
                .organization(organization)
                .build()).getId();
        grant(assigneeId, RoleCode.OUTBOUND_STAFF);
        login(organization.getId(), "ROLE_ORG_ADMIN");
        mockMvc.perform(patch(TASK + "/assignee", task.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"assigneeId\":" + assigneeId + "}"))
                .andExpect(status().isOk());
        login(organization.getId(), "ROLE_OUTBOUND_STAFF");
        return assigneeId;
    }

    private void grant(Long targetUserId, RoleCode role) {
        userRoleRepository.save(new UserRole(userRepository.findById(targetUserId).orElseThrow(),
                roleRepository.findByRoleCode(role)));
    }

    private void login(Long organizationId, String role) {
        JwtPrincipal principal = new JwtPrincipal(userId, organizationId, "picking-tester",
                List.of(new SimpleGrantedAuthority(role)));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    // 6개(먼저 만료)와 4개 LOT으로 나눠 전부 할당하고 생성된 작업을 돌려준다
    private PickingTask allocateTwoLots() throws Exception {
        stock.addLot(1, 1, product.getId(), REQUESTED_AT.toLocalDate().plusDays(30), 6);
        stock.addLot(2, 2, product.getId(), REQUESTED_AT.toLocalDate().plusDays(60), 4);
        mockMvc.perform(post(ORDER + "/allocate", orderId)).andExpect(status().isOk());
        return pickingRepository.findByOutboundOrderId(orderId).orElseThrow();
    }

    private PickingTask startedTask() throws Exception {
        PickingTask task = allocateTwoLots();
        start(task).andExpect(status().isOk());
        return task;
    }

    private PickingTask completedTask() throws Exception {
        PickingTask task = startedTask();
        complete(task, line(task, 0, 6, null), line(task, 1, 4, null)).andExpect(status().isOk());
        return task;
    }

    // ---------- 요청 ----------

    private ResultActions start(PickingTask task) throws Exception {
        return mockMvc.perform(post(TASK + "/start", task.getId()));
    }

    private ResultActions complete(PickingTask task, String... lines) throws Exception {
        return mockMvc.perform(post(TASK + "/complete", task.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"lines\":[" + String.join(",", lines) + "]}"));
    }

    private ResultActions inspect(String result, String reason) throws Exception {
        return mockMvc.perform(post(ORDER + "/inspection", orderId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"result\":\"" + result + "\",\"reason\":" + quote(reason) + "}"));
    }

    private String line(PickingTask task, int index, int quantity, String shortReason) {
        return lineJson(new ArrayList<>(task.getLines()).get(index).getId(), quantity, shortReason);
    }

    private String lineJson(Long lineId, int quantity, String shortReason) {
        return "{\"pickingLineId\":" + lineId + ",\"quantity\":" + quantity
                + ",\"shortReason\":" + quote(shortReason) + "}";
    }

    private String quote(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    // ---------- 확인 ----------

    private void expectAllocationStatus(String allocationStatus) throws Exception {
        mockMvc.perform(get(ORDER + "/allocations", orderId))
                .andExpect(jsonPath("$.data[0].status").value(allocationStatus))
                .andExpect(jsonPath("$.data[1].status").value(allocationStatus));
    }

    private void expectInvalidState(ResultActions actions) throws Exception {
        actions.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    private void expectValidationFailed(ResultActions actions) throws Exception {
        actions.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    private void expectForbidden(ResultActions actions) throws Exception {
        actions.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    private void expectNotFound(ResultActions actions) throws Exception {
        actions.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
}
