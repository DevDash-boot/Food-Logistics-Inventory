package com.foodlogistics.outbound.picking;

import com.foodlogistics.common.DisableForeignKeys;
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
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.outbound.allocation.AllocationTestConfig;
import com.foodlogistics.outbound.allocation.FakeAllocationStockPort;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrder;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRepository;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
import com.jayway.jsonpath.JsonPath;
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

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 묶음 피킹 흐름을 HTTP 수준에서 확인한다. (#9)
// 동시 묶기와 전체 롤백은 PickingWaveConcurrencyTest가 확인한다.
@SpringBootTest
@AutoConfigureMockMvc
@Import(AllocationTestConfig.class)
@Transactional
@DisableForeignKeys
class PickingWaveApiTest {

    private static final String ORDER = "/api/outbound-orders/{id}";
    private static final String WAVE = "/api/picking-waves/{id}";
    private static final String TASK = "/api/picking-tasks/{id}";
    private static final LocalDateTime REQUESTED_AT = LocalDateTime.now().plusDays(7);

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
    RoleRepository roleRepository;
    @Autowired
    UserRoleRepository userRoleRepository;
    @Autowired
    PickingRepository pickingRepository;
    @Autowired
    FakeAllocationStockPort stock;

    private Organization organization;
    private Product product;
    private Customer customer;
    private Long userId;

    @BeforeEach
    void setUp() {
        stock.reset();
        organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "묶음 API 조직"));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-WAVE").name("테스트 상품").storageType(StorageType.CHILLED).build());
        customer = customerRepository.save(Customer.create(organization, "W001", "묶음 출고처", null));
        userId = saveUser("a");
        login("ROLE_OUTBOUND_STAFF", userId);
    }

    // ---------- 묶기 ----------

    @Test
    void 같은_재고의_작업을_묶으면_한_줄로_합쳐진다() throws Exception {
        stock.addLot(1, 1, product.getId(), REQUESTED_AT.toLocalDate().plusDays(30), 100);
        Long first = allocatedTask(10);
        Long second = allocatedTask(5);

        createWave(second, first)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.tasks.length()").value(2))
                .andExpect(jsonPath("$.data.walkLines.length()").value(1))
                .andExpect(jsonPath("$.data.walkLines[0].expirationDate")
                        .value(REQUESTED_AT.toLocalDate().plusDays(30).toString()))
                .andExpect(jsonPath("$.data.walkLines[0].totalQuantity").value(15))
                .andExpect(jsonPath("$.data.walkLines[0].items.length()").value(2));
        mockMvc.perform(get("/api/picking-tasks").param("outboundOrderId", orderIdOf(first).toString()))
                .andExpect(jsonPath("$.data.content[0].waveId").isNumber());
    }

    @Test
    void 위치가_다른_줄은_위치순으로_나온다() throws Exception {
        stock.addLot(1, 1, product.getId(), REQUESTED_AT.toLocalDate().plusDays(30), 10);
        stock.addLot(2, 2, product.getId(), REQUESTED_AT.toLocalDate().plusDays(60), 10);
        stock.locationCode(1, "B-01-01");
        stock.locationCode(2, "A-01-01");
        Long first = allocatedTask(10);
        Long second = allocatedTask(5);

        String body = body(createWave(first, second).andExpect(status().isCreated()));

        List<String> locations = JsonPath.read(body, "$.data.walkLines[*].locationCode");
        assertThat(locations).containsExactly("A-01-01", "B-01-01");
        assertThat(JsonPath.<List<Integer>>read(body, "$.data.walkLines[*].pickSequence")).containsExactly(1, 2);
    @Test
    void 위치_코드와_LOT가_같아도_창고가_다르면_줄을_나눈다() throws Exception {
        stock.addLot(1, 1, product.getId(), REQUESTED_AT.toLocalDate().plusDays(30), 10);
        stock.addLot(2, 1, product.getId(), REQUESTED_AT.toLocalDate().plusDays(30), 100);
        stock.location(1, "제1창고", "A-01-01");
        stock.location(2, "제2창고", "A-01-01");
        Long first = allocatedTask(10);
        Long second = allocatedTask(5);

        String body = body(createWave(first, second).andExpect(status().isCreated()));

        assertThat(JsonPath.<List<String>>read(body, "$.data.walkLines[*].warehouseName"))
                .containsExactly("제1창고", "제2창고");
        assertThat(JsonPath.<List<Integer>>read(body, "$.data.walkLines[*].totalQuantity")).containsExactly(10, 5);
        assertThat(JsonPath.<List<String>>read(body, "$.data.walkLines[*].productName"))
                .containsOnly("테스트 상품");
        assertThat(JsonPath.<List<String>>read(body, "$.data.tasks[*].lines[*].warehouseName"))
                .containsExactly("제1창고", "제2창고");
    }

    }

    @Test
    void 묶기_규칙을_어기면_거부한다() throws Exception {
        stock.addLot(1, 1, product.getId(), REQUESTED_AT.toLocalDate().plusDays(30), 100);
        Long first = allocatedTask(10);
        Long second = allocatedTask(5);
        Long third = allocatedTask(5);
        Long fourth = allocatedTask(5);

        createWave(first).andExpect(status().isBadRequest());
        createWave(first, first).andExpect(status().isBadRequest());
        createWave(first, 999_999L).andExpect(status().isNotFound());

        mockMvc.perform(post(TASK + "/start", fourth)).andExpect(status().isOk());
        createWave(third, fourth).andExpect(status().isConflict());
    }

    @Test
    void 이미_묶인_작업은_다시_묶을_수_없다() throws Exception {
        Long[] wave = wave();
        Long third = allocatedTask(5);

        createWave(wave[1], third).andExpect(status().isConflict());
    }

    @Test
    void 다른_조직은_조회할_수_없다() throws Exception {
        Long waveId = wave()[0];
        Organization other = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "다른 조직"));
        login("ROLE_OUTBOUND_STAFF", userId, other.getId());

        mockMvc.perform(get(WAVE, waveId)).andExpect(status().isNotFound());
        mockMvc.perform(post(WAVE + "/start", waveId)).andExpect(status().isNotFound());
    }

    @Test
    void 다른_담당_역할은_조회만_되고_변경은_403이다() throws Exception {
        Long[] wave = wave();
        login("ROLE_INBOUND_STAFF", userId);

        mockMvc.perform(get(WAVE, wave[0])).andExpect(status().isOk());
        createWave(wave[1], wave[2]).andExpect(status().isForbidden());
        mockMvc.perform(post(WAVE + "/start", wave[0])).andExpect(status().isForbidden());
        mockMvc.perform(delete(WAVE + "/tasks/{taskId}", wave[0], wave[1])).andExpect(status().isForbidden());
    }

    // ---------- 시작·완료 ----------

    @Test
    void 묶음을_완료하면_작업별_수량이_반영된다() throws Exception {
        Long[] wave = wave();
        String started = body(start(wave[0]).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_PROGRESS")));

        complete(wave[0], lines(started))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.tasks[0].pickingStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.data.tasks[0].lines[0].quantity").value(10))
                .andExpect(jsonPath("$.data.tasks[1].lines[0].quantity").value(5))
                .andExpect(jsonPath("$.data.tasks[1].outboundStatus").value("INSPECTING"));
    }

    @Test
    void 묶인_작업은_개별로_시작하거나_완료할_수_없다() throws Exception {
        Long[] wave = wave();

        mockMvc.perform(post(TASK + "/start", wave[1])).andExpect(status().isConflict());
        String started = body(start(wave[0]));
        mockMvc.perform(post(TASK + "/complete", wave[1]).contentType(MediaType.APPLICATION_JSON)
                .content("{\"lines\":[" + lines(started) + "]}")).andExpect(status().isConflict());
    }

    // ---------- 묶음 정리 ----------

    @Test
    void 작업을_빼_한_건만_남으면_묶음이_해체된다() throws Exception {
        Long[] wave = wave();

        mockMvc.perform(delete(WAVE + "/tasks/{taskId}", wave[0], wave[2])).andExpect(status().isOk());

        mockMvc.perform(get(WAVE, wave[0])).andExpect(status().isNotFound());
        assertThat(pickingRepository.findById(wave[1]).orElseThrow().getWave()).isNull();
    }

    @Test
    void 세_건에서_한_건을_빼면_묶음은_남는다() throws Exception {
        stock.addLot(1, 1, product.getId(), REQUESTED_AT.toLocalDate().plusDays(30), 100);
        Long first = allocatedTask(10);
        Long second = allocatedTask(5);
        Long third = allocatedTask(5);
        Long waveId = idOf(body(createWave(first, second, third)));

        mockMvc.perform(delete(WAVE + "/tasks/{taskId}", waveId, third))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tasks.length()").value(2));
    }

    @Test
    void 할당을_해제하면_묶음이_정리된다() throws Exception {
        Long[] wave = wave();

        mockMvc.perform(post(ORDER + "/release", orderIdOf(wave[2]))).andExpect(status().isOk());

        mockMvc.perform(get(WAVE, wave[0])).andExpect(status().isNotFound());
        assertThat(pickingRepository.findById(wave[1]).orElseThrow().getWave()).isNull();
    }

    @Test
    void 검수_불합격으로_다시_열면_묶음에서_빠진다() throws Exception {
        Long[] wave = wave();
        complete(wave[0], lines(body(start(wave[0])))).andExpect(status().isOk());

        mockMvc.perform(post(ORDER + "/inspection", orderIdOf(wave[2])).contentType(MediaType.APPLICATION_JSON)
                .content("{\"result\":\"FAILED\",\"reason\":\"수량 불일치\"}")).andExpect(status().isCreated());

        assertThat(pickingRepository.findById(wave[2]).orElseThrow().getWave()).isNull();
        mockMvc.perform(post(TASK + "/start", wave[2])).andExpect(status().isOk());
    }

    @Test
    void 담당자를_바꾸면_묶음_전체가_바뀐다() throws Exception {
        Long[] wave = wave();
        start(wave[0]).andExpect(status().isOk());
        Long nextUserId = saveUser("b");
        login("ROLE_ORG_ADMIN", userId);

        mockMvc.perform(patch(TASK + "/assignee", wave[1]).contentType(MediaType.APPLICATION_JSON)
                .content("{\"assigneeId\":" + nextUserId + "}")).andExpect(status().isOk());

        mockMvc.perform(get(WAVE, wave[0]))
                .andExpect(jsonPath("$.data.assigneeId").value(nextUserId))
                .andExpect(jsonPath("$.data.tasks[0].assigneeId").value(nextUserId))
                .andExpect(jsonPath("$.data.tasks[1].assigneeId").value(nextUserId));
    }

    // ---------- 준비 ----------

    private Long saveUser(String suffix) {
        User saved = userRepository.save(User.builder()
                .loginId("wave-api-" + organization.getId() + suffix)
                .encodedPassword("test-hash")
                .name("묶음 테스트 " + suffix)
                .organization(organization)
                .build());
        userRoleRepository.save(new UserRole(saved, roleRepository.findByRoleCode(RoleCode.OUTBOUND_STAFF)));
        return saved.getId();
    }

    private void login(String role, Long loginUserId) {
        login(role, loginUserId, organization.getId());
    }

    private void login(String role, Long loginUserId, Long organizationId) {
        JwtPrincipal principal = new JwtPrincipal(loginUserId, organizationId, "wave-tester",
                List.of(new SimpleGrantedAuthority(role)));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    private Long allocatedTask(int quantity) throws Exception {
        OutboundOrder order = OutboundOrder.create(organization, customer, REQUESTED_AT);
        order.addLine(product, quantity);
        Long orderId = outboundOrderRepository.save(order).getId();
        mockMvc.perform(post(ORDER + "/allocate", orderId)).andExpect(status().isOk());
        return pickingRepository.findByOutboundOrderId(orderId).orElseThrow().getId();
    }

    // 10개와 5개 작업 두 건의 묶음. 순서대로 묶음, 첫 작업, 둘째 작업 번호
    private Long[] wave() throws Exception {
        stock.addLot(1, 1, product.getId(), REQUESTED_AT.toLocalDate().plusDays(30), 100);
        Long first = allocatedTask(10);
        Long second = allocatedTask(5);
        Long waveId = idOf(body(createWave(first, second).andExpect(status().isCreated())));
        return new Long[]{waveId, first, second};
    }

    private Long orderIdOf(Long taskId) {
        return pickingRepository.findById(taskId).orElseThrow().getOutboundOrder().getId();
    }

    private ResultActions createWave(Long... taskIds) throws Exception {
        String ids = List.of(taskIds).stream().map(String::valueOf).collect(Collectors.joining(","));
        return mockMvc.perform(post("/api/picking-waves").contentType(MediaType.APPLICATION_JSON)
                .content("{\"taskIds\":[" + ids + "]}"));
    }

    private ResultActions start(Long waveId) throws Exception {
        return mockMvc.perform(post(WAVE + "/start", waveId));
    }

    private ResultActions complete(Long waveId, String lines) throws Exception {
        return mockMvc.perform(post(WAVE + "/complete", waveId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"lines\":[" + lines + "]}"));
    }

    // 할당 수량 그대로 피킹하는 입력
    private String lines(String waveBody) {
        List<Map<String, Object>> items = JsonPath.read(waveBody, "$.data.walkLines[*].items[*]");
        return items.stream()
                .map(item -> "{\"pickingLineId\":" + item.get("pickingLineId")
                        + ",\"quantity\":" + item.get("allocatedQuantity") + "}")
                .collect(Collectors.joining(","));
    }

    private String body(ResultActions actions) throws Exception {
        return actions.andReturn().getResponse().getContentAsString();
    }

    private Long idOf(String body) {
        return ((Number) JsonPath.read(body, "$.data.id")).longValue();
    }

    @Test
    void 작업이_많아_감사_로그_한도를_넘어도_묶을_수_있다() throws Exception {
        stock.addLot(1, 1, product.getId(), REQUESTED_AT.toLocalDate().plusDays(30), 100);
        Long[] taskIds = new Long[90];
        for (int i = 0; i < taskIds.length; i++) {
            taskIds[i] = allocatedTask(1);
        }

        createWave(taskIds).andExpect(status().isCreated());
    }
}
