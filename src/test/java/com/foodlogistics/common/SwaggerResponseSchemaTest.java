package com.foodlogistics.common;

import com.foodlogistics.account.user.RoleCode;
import com.foodlogistics.account.user.RoleRepository;
import com.foodlogistics.account.user.UserRole;
import com.foodlogistics.account.user.UserRoleRepository;
import com.foodlogistics.assistant.AssistantRes;
import com.foodlogistics.assistant.AssistantResponseType;
import com.foodlogistics.assistant.AssistantService;
import com.foodlogistics.common.audit.AuditLog;
import com.foodlogistics.common.audit.AuditLogRepository;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalanceRepository;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLotRepository;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransaction;
import com.foodlogistics.inventory.domain.inventoryTransaction.InventoryTransactionRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocalRepository;
import com.foodlogistics.subscription.billing.PaymentWebhookService;
import com.foodlogistics.subscription.portone.PortOnePaymentGateway;
import com.foodlogistics.subscription.portone.PortOneWebhookVerifier;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpHeaders;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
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
import com.foodlogistics.outbound.shipment.ShipmentTestConfig;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
import com.foodlogistics.subscription.billing.Subscription;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Swagger 응답 스키마의 필드가 실제 응답 JSON의 필드와 같은지 확인한다. (#14 14-1 ③)
// 전 파트의 API를 업무 흐름 순서로 호출해 중첩 객체와 목록 첫 항목까지 비교한다.
// Swagger에 있는 /api 는 모두 호출하거나 NOT_COMPARED에 사유를 적어야 한다.
// /v3/api-docs는 local 프로필에서만 열리므로 local 프로필로 띄운다.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:schematestdb",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        // local 프로필의 시작 문장은 MySQL 전용이라 H2에서는 바꾼다
        "spring.datasource.hikari.connection-init-sql=SELECT 1",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "JWT_SECRET=0123456789012345678901234567890123456789012345678901234567890123",
        "wms.assistant.enabled=true"
})
@Import({AllocationTestConfig.class, ShipmentTestConfig.class})
@Transactional
class SwaggerResponseSchemaTest {

    private static final String SCHEMA_PREFIX = "#/components/schemas/";

    // 스키마에는 있지만 값이 null이면 응답에서 빠지는 필드(NON_NULL), 키는 "위치 필드"
    private static final java.util.Set<String> OMITTED_WHEN_NULL = java.util.Set.of(
            // 가용 수량은 출고 요청 상세와 목록의 일부 상태에서만 채운다
            "GET /api/outbound-orders.data.content[].lines[] availableQuantity",
            "POST /api/outbound-orders.data.lines[] availableQuantity",
            "PATCH /api/outbound-orders/{id}/lines/{lineId}.data.lines[] availableQuantity",
            "PATCH /api/outbound-orders/{id}/priority.data.lines[] availableQuantity",
            "PATCH /api/outbound-orders/{id}.data.lines[] availableQuantity",
            "POST /api/outbound-orders/{id}/copy.data.lines[] availableQuantity",
            "POST /api/outbound-orders/{id}/cancel.data.lines[] availableQuantity",
            // 반품 검수 전에는 검수 결과가 없다
            "POST /api/returns.data inspection",
            "GET /api/returns.data.content[] inspection",
            "GET /api/returns/{id}.data inspection",
            "POST /api/inventory/disposal-requests.data decidedById",
            "POST /api/inventory/disposal-requests.data decidedByName",
            "POST /api/inventory/disposal-requests.data decidedAt",
            "POST /api/inventory/disposal-requests.data rejectionReason",
            "POST /api/inventory/disposal-requests.data completedAt",
            "POST /api/inventory/disposal-requests/{id}/approve.data rejectionReason",
            "POST /api/inventory/disposal-requests/{id}/approve.data completedAt",
            "POST /api/inventory/disposal-requests/{id}/reject.data completedAt",
            "POST /api/inventory/disposal-requests/{id}/process.data rejectionReason",
            "GET /api/inventory/disposal-requests/{id}.data rejectionReason",
            "GET /api/inventory/disposal-requests.data.content[] rejectionReason"
    );

    // 대조하지 않는 API와 사유
    private static final java.util.Map<String, String> NOT_COMPARED = java.util.Map.of(
            "POST /api/assistant/index/reload", "문서 검색(Ollama)을 켠 환경에서만 성공한다"
    );

    // 비어 있어도 되는 목록
    private static final java.util.Set<String> EMPTY_ALLOWED = java.util.Set.of(
            "GET /api/assistant/sources.data",
            // 댓글이 달리기 전의 게시글
            "POST /api/notices.data.comments",
            "GET /api/notices/{id}.data.comments",
            "PATCH /api/notices/{id}.data.comments",
            "POST /api/handovers.data.comments"
    );

    // 호출한 API 한 건: 메서드, 명세 경로, 상태, 실제 응답
    private record Call(HttpMethod method, String specPath, int status, JsonNode body) {
    }

    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    // 외부 연동(포트원, AI)은 가짜로 바꾼다
    @MockitoBean
    private PortOnePaymentGateway portOnePaymentGateway;
    @MockitoBean
    private PortOneWebhookVerifier portOneWebhookVerifier;
    @MockitoBean
    private PaymentWebhookService paymentWebhookService;
    @MockitoBean
    private AssistantService assistantService;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    OrganizationRepository organizationRepository;
    @Autowired
    ProductRepository productRepository;
    @Autowired
    CustomerRepository customerRepository;
    @Autowired
    OutboundOrderRepository outboundOrderRepository;
    @Autowired
    UserRepository userRepository;

    @Autowired
    org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;
    @Autowired
    PickingRepository pickingRepository;
    @Autowired
    FakeAllocationStockPort allocationStock;
    @Autowired
    InventoryLotRepository inventoryLotRepository;
    @Autowired
    InventoryBalanceRepository inventoryBalanceRepository;
    @Autowired
    InventoryTransactionRepository inventoryTransactionRepository;
    @Autowired
    StorageLocalRepository storageLocationRepository;
    @Autowired
    AuditLogRepository auditLogRepository;
    @Autowired
    UserRoleRepository userRoleRepository;
    @Autowired
    RoleRepository roleRepository;
    @Autowired
    EntityManager entityManager;

    private final List<Call> calls = new ArrayList<>();
    private Organization organization;
    private Product product;
    private Customer customer;
    private Long userId;
    private Long orderId;
    private Long lotId;

    @BeforeEach
    void setUp() {
        allocationStock.reset();
        organization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "스키마 대조 조직"));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-SCHEMA").name("스키마 상품").storageType(StorageType.CHILLED).status(InventoryStatus.ACTIVE).build());
        customer = customerRepository.save(Customer.create(organization, "C-SCHEMA", "스키마 출고처", null));
        OutboundOrder order = OutboundOrder.create(organization, customer, LocalDateTime.now().plusDays(7));
        order.addLine(product, 10);
        orderId = outboundOrderRepository.save(order).getId();
        userId = userRepository.save(User.builder()
                .loginId("schema-" + organization.getId())
                .encodedPassword(passwordEncoder.encode("test1234"))
                .name("스키마 대조 테스트")
                .organization(organization)
                .build()).getId();
        userRoleRepository.save(new UserRole(userRepository.findById(userId).orElseThrow(),
                roleRepository.findByRoleCode(RoleCode.ORG_ADMIN)));

        JwtPrincipal principal = new JwtPrincipal(userId, organization.getId(), "schema-tester",
                Arrays.stream(RoleCode.values())
                        .<GrantedAuthority>map(role -> new SimpleGrantedAuthority("ROLE_" + role.name()))
                        .toList());
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    @Test
    void 전체_API_응답의_필드가_Swagger_스키마와_같다() throws Exception {
        outboundFlow();
        outboundExceptionFlow();
        outboundManagementFlow();
        returnFlow();
        inboundFlow();
        masterDataFlow();
        inventoryFlow();
        disposalFlow();
        boardFlow();
        accountFlow();
        subscriptionFlow();
        etcFlow();

        JsonNode docs = objectMapper.readTree(
                mockMvc.perform(request(HttpMethod.GET, "/v3/api-docs")).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString());

        TreeSet<String> differences = new TreeSet<>();
        TreeSet<String> notCalled = new TreeSet<>();
        java.util.Set<String> called = calls.stream()
                .map(call -> call.method() + " " + call.specPath())
                .collect(Collectors.toSet());
        JsonNode paths = docs.path("paths");
        for (String path : names(paths)) {
            for (String method : names(paths.path(path))) {
                String key = method.toUpperCase() + " " + path;
                if (path.startsWith("/api/") && !called.contains(key) && !NOT_COMPARED.containsKey(key)) {
                    notCalled.add(key);
                }
            }
        }

        for (Call call : calls) {
            // 201은 ResponseEntity 상태가 동적이라 Swagger에 200으로만 나올 수 있어 2xx 첫 응답으로 대신한다
            JsonNode responses = docs.path("paths").path(call.specPath())
                    .path(call.method().name().toLowerCase()).path("responses");
            JsonNode content = responses.path(String.valueOf(call.status())).path("content");
            if (content.isMissingNode()) {
                content = responses.path("200").path("content");
            }
            // 204처럼 본문이 없는 응답은 비교할 필드가 없다
            if (call.body().isMissingNode()) {
                continue;
            }
            if (content.isMissingNode()) {
                differences.add(call.method() + " " + call.specPath() + " Swagger에 " + call.status() + " 응답이 없다");
                continue;
            }
            JsonNode schema = content.values().iterator().next().path("schema");
            compare(docs, schema, call.body(), call.method() + " " + call.specPath(), differences);
        }

        assertThat(notCalled).as("대조하지 않은 API").isEmpty();
        assertThat(differences).as("실제 응답과 Swagger 스키마의 필드가 다른 곳").isEmpty();
    }

    // ---------- 업무 흐름 ----------

    // 등록 조회 → 할당 → 피킹 → 검수 → 확정, 이후 LOT 추적과 리콜
    private void outboundFlow() throws Exception {
        InventoryLot lot = saveLot("LOT-SCHEMA-OUT", LocalDate.now().plusDays(100));
        lotId = lot.getId();
        InventoryLot lot2 = saveLot("LOT-SCHEMA-OUT2", LocalDate.now().plusDays(200));
        allocationStock.addLot(1, lotId, product.getId(), lot.getExpirationDate(), 6);
        allocationStock.addLot(2, lot2.getId(), product.getId(), lot2.getExpirationDate(), 4);

        get("/api/outbound-orders/{id}", orderId);
        get("/api/outbound-orders");
        get("/api/outbound-orders/summary");
        get("/api/outbound-orders/{id}/stock-check", orderId);
        post("/api/customers", 201, "{\"code\":\"C-NEW\",\"name\":\"새 출고처\",\"address\":\"서울\"}");
        get("/api/customers");
        post("/api/outbound-orders/{id}/allocate", 200, null, orderId);
        get("/api/outbound-orders/{id}/allocations", orderId);
        get("/api/picking-tasks");

        PickingTask task = pickingRepository.findByOutboundOrderId(orderId).orElseThrow();
        List<PickingLine> lines = new ArrayList<>(task.getLines());
        String completeBody = "{\"lines\":[" + lineJson(lines.get(0), 6, null) + "," + lineJson(lines.get(1), 4, null) + "]}";
        Long taskId = task.getId();
        post("/api/picking-tasks/{id}/start", 200, null, taskId);
        post("/api/picking-tasks/{id}/complete", 200, completeBody, taskId);
        post("/api/outbound-orders/{id}/inspection", 201, "{\"result\":\"PASSED\",\"reason\":null}", orderId);
        post("/api/outbound-orders/{id}/confirm", 200, null, orderId);

        getAt("/api/outbound-orders/lot-trace?lotId={lotId}", "/api/outbound-orders/lot-trace", lotId);
        get("/api/outbound-orders/lot-trace/lots");
        // 리콜 응답의 pendingOrders에 담길 할당 상태 출고 요청
        allocationStock.addLot(5, lotId, product.getId(), lot.getExpirationDate(), 1);
        post("/api/outbound-orders/{id}/allocate", 200, null, newOrder(1).path("id").asLong());
        long recallId = post("/api/lot-recalls", 201, "{\"lotId\":" + lotId + ",\"reason\":\"세균 검출\"}")
                .path("data").path("recall").path("id").asLong();
        get("/api/lot-recalls");
        post("/api/lot-recalls/{id}/release", 200, null, recallId);
    }

    // 수량·우선순위 변경, 할당 해제, 취소, 담당자 변경, 부족 피킹, 피킹 통계
    private void outboundExceptionFlow() throws Exception {
        allocationStock.reset();
        allocationStock.addLot(3, lotId, product.getId(), LocalDate.now().plusDays(100), 100);

        JsonNode created = newOrder(5);
        long changed = created.path("id").asLong();
        long lineId = created.path("lines").get(0).path("id").asLong();
        patch("/api/outbound-orders/{id}/lines/{lineId}", "{\"requestedQuantity\":3}", changed, lineId);
        patch("/api/outbound-orders/{id}/priority", "{\"priority\":\"HIGH\"}", changed);
        post("/api/outbound-orders/{id}/allocate", 200, null, changed);
        post("/api/outbound-orders/{id}/release", 200, null, changed);
        post("/api/outbound-orders/{id}/cancel", 200, null, changed);

        // 진행 중인 작업 (방치 작업 조회, 담당자 변경)
        PickingTask stalled = startedTask(2);
        ReflectionTestUtils.setField(stalled, "startedAt", LocalDateTime.now().minusHours(5));
        pickingRepository.saveAndFlush(stalled);
        getAt("/api/picking-tasks/stalled?minutes=30", "/api/picking-tasks/stalled");
        User other = userRepository.save(User.builder()
                .loginId("schema-other-" + organization.getId())
                .encodedPassword("test-hash")
                .name("다른 작업자")
                .organization(organizationRepository.findById(organization.getId()).orElseThrow())
                .build());
        userRoleRepository.save(new UserRole(other, roleRepository.findByRoleCode(RoleCode.OUTBOUND_STAFF)));
        Long otherId = other.getId();
        patch("/api/picking-tasks/{id}/assignee", "{\"assigneeId\":" + otherId + "}", stalled.getId());

        // 부족 사유가 있는 완료, 평균보다 훨씬 오래 걸린 작업
        PickingTask slow = startedTask(2);
        Long slowId = slow.getId();
        post("/api/picking-tasks/{id}/complete", 200,
                "{\"lines\":[" + lineJson(slow.getLines().iterator().next(), 1, "파손") + "]}", slowId);
        PickingTask completed = pickingRepository.findById(slowId).orElseThrow();
        ReflectionTestUtils.setField(completed, "startedAt", LocalDateTime.now().minusHours(10));
        pickingRepository.saveAndFlush(completed);

        String range = "?from=" + LocalDate.now().minusDays(1) + "&to=" + LocalDate.now().plusDays(1);
        getAt("/api/picking-tasks/productivity" + range, "/api/picking-tasks/productivity");
        getAt("/api/picking-tasks/productivity/daily" + range, "/api/picking-tasks/productivity/daily");
        getAt("/api/picking-tasks/slow" + range + "&factor=1.1", "/api/picking-tasks/slow");
        getAt("/api/picking-tasks/short-reasons" + range, "/api/picking-tasks/short-reasons");
        getAt("/api/picking-tasks/assignees", "/api/picking-tasks/assignees");
    }

    // 요청 변경·복사·일괄 할당, 보류 재개, 묶음 피킹, 확정 결과와 실적, 출고처 관리, 마감 설정
    private void outboundManagementFlow() throws Exception {
        // 확정 결과 재조회는 위치 재고 행이 필요해 실제 잔고 id를 가짜 재고에 쓴다
        long warehouseId = dataId(post("/api/warehouses", 201, "{\"code\":\"WH-OUT\",\"name\":\"출고 창고\"}"));
        long locationId = dataId(post("/api/warehouses/{id}/locations", 201,
                "{\"code\":\"O-01\",\"storageType\":\"CHILLED\",\"capacity\":1000}", warehouseId));
        InventoryLot lot = saveLot("LOT-SCHEMA-SHIP", LocalDate.now().plusDays(100));
        InventoryBalance balance = InventoryBalance.builder()
                .inventoryLot(lot)
                .storageLocation(storageLocationRepository.findById(locationId).orElseThrow())
                .build();
        balance.increaseAvailable(100);
        long balanceId = inventoryBalanceRepository.save(balance).getId();
        allocationStock.reset();
        allocationStock.addLot(balanceId, lot.getId(), product.getId(), lot.getExpirationDate(), 100);

        JsonNode editable = newOrder(2);
        long editableId = editable.path("id").asLong();
        get("/api/outbound-orders/{id}/allocation-preview", editableId);
        patch("/api/outbound-orders/{id}", "{\"requestedDate\":\"" + LocalDateTime.now().plusDays(9) + "\"}",
                editableId);
        post("/api/outbound-orders/{id}/copy", 201, null, editableId);
        post("/api/outbound-orders/allocate-batch", 200, "{\"outboundOrderIds\":[" + editableId + "]}");
        get("/api/outbound-orders/{id}/history", editableId);

        // 검수 불합격 보류 → 재개 → 재피킹 → 합격 → 확정
        PickingTask held = startedTask(2);
        Long heldId = held.getId();
        Long heldOrderId = held.getOutboundOrder().getId();
        String picked = "{\"lines\":[" + lineJson(held.getLines().iterator().next(), 2, null) + "]}";
        post("/api/picking-tasks/{id}/complete", 200, picked, heldId);
        post("/api/outbound-orders/{id}/inspection", 201,
                "{\"result\":\"FAILED\",\"reason\":\"포장 파손\",\"hold\":true}", heldOrderId);
        post("/api/picking-tasks/{id}/resume", 200, null, heldId);
        post("/api/picking-tasks/{id}/start", 200, null, heldId);
        post("/api/picking-tasks/{id}/complete", 200, picked, heldId);
        post("/api/outbound-orders/{id}/inspection", 201, "{\"result\":\"PASSED\"}", heldOrderId);
        post("/api/outbound-orders/{id}/confirm", 200, null, heldOrderId);
        get("/api/outbound-orders/{id}/shipment", heldOrderId);

        // 덜 담은 재고, 재고 일부만 잡고 오래 기다리는 요청
        PickingTask shortPicked = startedTask(2);
        post("/api/picking-tasks/{id}/complete", 200,
                "{\"lines\":[" + lineJson(shortPicked.getLines().iterator().next(), 1, "파손") + "]}", shortPicked.getId());
        get("/api/picking-tasks/short-stocks");
        long waitingId = newOrder(1000).path("id").asLong();
        post("/api/outbound-orders/{id}/allocate", 200, null, waitingId);
        entityManager.flush();
        entityManager.createNativeQuery("update allocation_tb set created_at = :at where outbound_order_id = :id")
                .setParameter("at", LocalDateTime.now().minusDays(2)).setParameter("id", waitingId).executeUpdate();
        getAt("/api/outbound-orders/partial-allocations", "/api/outbound-orders/partial-allocations");
        post("/api/outbound-orders/{id}/release", 200, null, waitingId);

        String range = "?from=" + LocalDate.now().minusDays(1) + "&to=" + LocalDate.now().plusDays(1);
        getAt("/api/outbound-orders/performance" + range, "/api/outbound-orders/performance");
        getAt("/api/shipping-inspections/fail-reasons" + range, "/api/shipping-inspections/fail-reasons");

        // 묶음 피킹
        List<Long> taskIds = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            long id = newOrder(1).path("id").asLong();
            post("/api/outbound-orders/{id}/allocate", 200, null, id);
            taskIds.add(pickingRepository.findByOutboundOrderId(id).orElseThrow().getId());
        }
        long waveId = dataId(post("/api/picking-waves", 201, "{\"taskIds\":" + taskIds + "}"));
        get("/api/picking-waves/{id}", waveId);
        call(HttpMethod.DELETE, "/api/picking-waves/{id}/tasks/{taskId}", "/api/picking-waves/{id}/tasks/{taskId}",
                200, null, waveId, taskIds.get(2));
        post("/api/picking-waves/{id}/start", 200, null, waveId);
        String waveLines = taskIds.subList(0, 2).stream()
                .map(id -> lineJson(pickingRepository.findById(id).orElseThrow().getLines().iterator().next(), 1, null))
                .collect(Collectors.joining(","));
        post("/api/picking-waves/{id}/complete", 200, "{\"lines\":[" + waveLines + "]}", waveId);

        long customerId = customer.getId();
        long spareId = dataId(post("/api/customers", 201, "{\"code\":\"C-SPARE\",\"name\":\"예비 출고처\"}"));
        patch("/api/customers/{id}", "{\"name\":\"바꾼 출고처\",\"address\":\"부산\"}", customerId);
        post("/api/customers/{id}/deactivate", 200, null, spareId);
        post("/api/customers/{id}/activate", 200, null, spareId);

        get("/api/outbound-settings");
        call(HttpMethod.PUT, "/api/outbound-settings/cutoff", "/api/outbound-settings/cutoff", 200,
                "{\"cutoffTime\":\"15:00\"}");
    }

    // 출고 완료 건의 반품 접수 → 검수 → 재입고, 격리, 폐기
    private void returnFlow() throws Exception {
        long warehouseId = dataId(post("/api/warehouses", 201,
                "{\"code\":\"WH-RET\",\"name\":\"반품 창고\"}"));

        long locationId = dataId(post("/api/warehouses/{id}/locations", 201,
                "{\"code\":\"R-01\",\"storageType\":\"CHILLED\",\"capacity\":100}",
                warehouseId));

        // 가짜 출고 처리에서 생략된 SHIPMENT 이력을 준비한다.
        InventoryBalance balance = inventoryBalanceRepository.save(
                InventoryBalance.builder()
                        .inventoryLot(inventoryLotRepository.findById(lotId).orElseThrow())
                        .storageLocation(storageLocationRepository.findById(locationId).orElseThrow())
                        .build()
        );

        inventoryTransactionRepository.save(
                InventoryTransaction.shipment(
                        balance,
                        6,
                        orderId,
                        userRepository.findById(userId).orElseThrow()
                )
        );

        long returnId = post("/api/returns", 201, "{\"outboundOrderId\":" + orderId
                + ",\"reason\":\"파손\",\"lines\":[{\"productId\":" + product.getId()
                + ",\"quantity\":1}]}")
                .path("data").path("id").asLong();

        get("/api/returns");
        get("/api/returns/{id}", returnId);
        post("/api/returns/{id}/inspection", 201,
                "{\"result\":\"QUARANTINE\",\"note\":\"외관 확인\"}", returnId);
        get("/api/returns/{id}", returnId);

        String stockBody = "{\"inventoryLotId\":" + lotId
                + ",\"storageLocationId\":" + locationId + ",\"quantity\":1";

        post("/api/returns/{id}/quarantine", 200,
                stockBody + ",\"reason\":\"품질 확인\"}", returnId);
        post("/api/returns/{id}/dispose-quarantine", 200,
                stockBody + ",\"reason\":\"재검 불합격\"}", returnId);
        post("/api/returns/{id}/restock", 200,
                stockBody + "}", inspectedReturn("RESTOCKABLE"));
        post("/api/returns/{id}/dispose", 200,
                "{\"quantity\":1,\"reason\":\"파손\"}", inspectedReturn("DISPOSE"));
    }

    private long inspectedReturn(String result) throws Exception {
        long returnId = dataId(post("/api/returns", 201, "{\"outboundOrderId\":" + orderId
                + ",\"reason\":\"파손\",\"lines\":[{\"productId\":" + product.getId() + ",\"quantity\":1}]}"));
        post("/api/returns/{id}/inspection", 201, "{\"result\":\"" + result + "\",\"note\":\"외관 확인\"}", returnId);
        return returnId;
    }

    // 입고 등록 → 수정 → 검수(일부 불합격) → 확정 → 격리분 반송
    private void inboundFlow() throws Exception {
        long supplierId = dataId(post("/api/suppliers", 201, "{\"code\":\"SUP-IN\",\"name\":\"입고 거래처\"}"));
        String orderBody = "{\"supplierId\":" + supplierId + ",\"expectedDate\":\"" + LocalDate.now().plusDays(1)
                + "\",\"inboundLines\":[{\"expectedQuantity\":10,\"productId\":" + product.getId() + "}]}";
        long inboundId = post("/api/inbound-orders", 201, orderBody).path("data").path("inboundOrderId").asLong();
        patch("/api/inbound-orders/{id}", "{\"expectedDate\":\"" + LocalDate.now().plusDays(2) + "\"}", inboundId);
        get("/api/inbound-orders");
        long inboundLineId = get("/api/inbound-orders/{id}", inboundId)
                .path("data").path("lineDetailRes").get(0).path("inboundLineId").asLong();
        post("/api/inbound-orders/{id}/inspection/start", 200, null, inboundId);
        post("/api/inbound-orders/{id}/inspection/cancel", 200, null, inboundId);
        post("/api/inbound-orders/{id}/inspection/start", 200, null, inboundId);
        post("/api/inbound-orders/{id}/inspection", 200, "{\"inspectionLines\":[{\"inboundLineId\":" + inboundLineId
                + ",\"lots\":[{\"receivedQuantity\":10,\"manufactureDate\":\"" + LocalDate.now().minusDays(1) + "T00:00:00"
                + "\",\"expirationDate\":\"" + LocalDate.now().plusDays(30) + "T00:00:00"
                + "\",\"reason\":\"포장 파손\",\"temperature\":5,\"passQuantity\":8,\"failQuantity\":2}]}]}", inboundId);
        post("/api/inbound-orders/{id}/confirm", 200, null, inboundId);
        get("/api/inbound-orders/{id}", inboundId);
        long holdId = get("/api/inbound-orders/quality-holds")
                .path("data").path("content").get(0).path("qualityHoldId").asLong();
        post("/api/inbound-orders/{id}/return-to-supplier", 200, "{\"qualityHoldId\":" + holdId
                + ",\"returnQuantity\":1,\"reason\":\"불량\",\"remainingQuantity\":2}", inboundId);
        get("/api/inbound-orders/return-to-supplier");

        // 적치: 창고·위치 준비 → 목록 → 시작 → 보류 → 재개 → 완료 → 상세
        long putawayWarehouseId = dataId(post("/api/warehouses", 201, "{\"code\":\"WH-PUT\",\"name\":\"적치 창고\"}"));
        long putawayLocationId = dataId(post("/api/warehouses/{id}/locations", 201,
                "{\"code\":\"P-01\",\"storageType\":\"CHILLED\",\"capacity\":100}", putawayWarehouseId));
        long putawayTaskId = get("/api/putaway-tasks").path("data").path("content").get(0).path("taskId").asLong();
        post("/api/putaway-tasks/{id}/start", 200, null, putawayTaskId);
        post("/api/putaway-tasks/{id}/hold", 200, "{\"holdReason\":\"위치 확인\"}", putawayTaskId);
        post("/api/putaway-tasks/{id}/start", 200, null, putawayTaskId);
        post("/api/putaway-tasks/{id}/complete", 200, "{\"storageLocationId\":" + putawayLocationId
                + ",\"quantity\":8,\"remainingQuantity\":8}", putawayTaskId);
        get("/api/putaway-tasks/{id}", putawayTaskId);

        long cancelId = post("/api/inbound-orders", 201, orderBody).path("data").path("inboundOrderId").asLong();
        post("/api/inbound-orders/{id}/cancel", 200, null, cancelId);
    }

    // 카테고리·상품·거래처·창고·보관 위치의 등록, 조회, 수정, 삭제
    private void masterDataFlow() throws Exception {
        long categoryId = dataId(post("/api/product-categories", 201, "{\"categoryGroup\":\"DAIRY\",\"name\":\"치즈\"}"));
        getAt("/api/product-categories?categoryGroup=DAIRY", "/api/product-categories");
        patch("/api/product-categories/{id}", "{\"name\":\"버터\"}", categoryId);
        delete("/api/product-categories/{id}", categoryId);

        long productId = dataId(post("/api/products", 201,
                "{\"sku\":\"SKU-NEW\",\"name\":\"새 상품\",\"storageType\":\"CHILLED\"}"));
        get("/api/products");
        get("/api/products/{id}", productId);
        patch("/api/products/{id}", "{\"name\":\"바꾼 상품\"}", productId);
        delete("/api/products/{id}", productId);

        long supplierId = dataId(post("/api/suppliers", 201, "{\"code\":\"SUP-DEL\",\"name\":\"삭제 거래처\"}"));
        get("/api/suppliers");
        patch("/api/suppliers/{id}", "{\"name\":\"바꾼 거래처\"}", supplierId);
        delete("/api/suppliers/{id}", supplierId);

        long warehouseId = dataId(post("/api/warehouses", 201, "{\"code\":\"WH-DEL\",\"name\":\"삭제 창고\"}"));
        get("/api/warehouses");
        patch("/api/warehouses/{id}", "{\"name\":\"바꾼 창고\"}", warehouseId);
        long locationId = dataId(post("/api/warehouses/{id}/locations", 201,
                "{\"code\":\"A-01\",\"storageType\":\"CHILLED\",\"capacity\":100}", warehouseId));
        get("/api/warehouses/{id}/locations", warehouseId);
        call(HttpMethod.PATCH, "/api/storage-locations/{locationId}?warehouseId=" + warehouseId,
                "/api/storage-locations/{locationId}", 200, "{\"code\":\"A-02\"}", locationId);
        call(HttpMethod.DELETE, "/api/storage-locations/{id}?warehouseId=" + warehouseId,
                "/api/storage-locations/{id}", 204, null, locationId);
        delete("/api/warehouses/{id}", warehouseId);
    }

    // 적치된 재고와 위치 사용량을 맞춘 뒤 실사와 이동 API를 검증한다.
    private void inventoryFlow() throws Exception {
        long warehouseId = dataId(post("/api/warehouses", 201, "{\"code\":\"WH-INV\",\"name\":\"재고 창고\"}"));
        long locationId = dataId(post("/api/warehouses/{id}/locations", 201,
                "{\"code\":\"B-01\",\"storageType\":\"CHILLED\",\"capacity\":100}", warehouseId));
        InventoryBalance balance = InventoryBalance.builder()
                .inventoryLot(saveLot("LOT-SCHEMA-INV", LocalDate.now().plusDays(1)))
                .storageLocation(storageLocationRepository.findById(locationId).orElseThrow())
                .build();
        balance.increaseAvailable(10);
        balance.getStorageLocation().increaseUsedCapacity(10);
        balance = inventoryBalanceRepository.save(balance);
        inventoryTransactionRepository.save(InventoryTransaction.putaway(
                balance, 10, 1L, userRepository.findById(userId).orElseThrow()));

        get("/api/inventory");
        get("/api/inventory/lots/{lotNumber}", "LOT-SCHEMA-INV");
        get("/api/inventory/expiring");
        get("/api/dashboard/stock-summary");
        get("/api/inventory/transactions");

        long cancelledId = dataId(post("/api/stocktakes", 201, """
                {"warehouseId":%d,"inventoryBalanceIds":[%d]}
                """.formatted(warehouseId, balance.getId())));
        post("/api/stocktakes/{id}/cancel", 200, null, cancelledId);
        long stocktakeId = dataId(post("/api/stocktakes", 201, """
                {"warehouseId":%d,"inventoryBalanceIds":[%d]}
                """.formatted(warehouseId, balance.getId())));
        get("/api/stocktakes");
        JsonNode detail = get("/api/stocktakes/{id}", stocktakeId);
        long lineId = detail.path("data").path("lines").path(0).path("stocktakeLineId").asLong();
        assertThat(lineId).isPositive();
        post("/api/stocktakes/{id}/complete", 200, """
                {"lines":[{"stocktakeLineId":%d,"countedQuantity":12}]}
                """.formatted(lineId), stocktakeId);
        post("/api/inventory/adjustments", 201, """
                {"stocktakeId":%d,"stocktakeLineId":%d,"quantityDelta":1,
                 "reasonType":"COUNT_ERROR","reason":"실측 수량 차이","requestId":"%s"}
                """.formatted(stocktakeId, lineId, java.util.UUID.randomUUID()));
        post("/api/stocktakes/{id}/close", 200, null, stocktakeId);

        movementFlow(warehouseId, locationId, balance.getInventoryLot().getId());
    }

    private void movementFlow(long warehouseId, long fromId, long lotId) throws Exception {
        long toId = dataId(post("/api/warehouses/{id}/locations", 201, """
                {"code":"B-02","storageType":"CHILLED","capacity":100}
                """, warehouseId));
        get("/api/storage-locations");
        get("/api/inventory/locations/{locationId}", fromId);

        String path = "/api/inventory/movements";
        String request = """
                {"inventoryLotId":%d,"fromLocationId":%d,"toLocationId":%d,
                 "quantity":2,"reason":"보관 위치 재배치"}
                """.formatted(lotId, fromId, toId);
        long completedId = dataId(post(path, 201, request));
        post(path + "/{id}/start", 200, null, completedId);
        post(path + "/{id}/complete", 200, null, completedId);

        long cancelledId = dataId(post(path, 201, request));
        post(path + "/{id}/cancel", 200, null, cancelledId);
        get(path);
    }

    private void boardFlow() throws Exception {
        String notice = "{\"title\":\"공지\",\"content\":\"내용\",\"pinned\":true}";
        long noticeId = dataId(post("/api/notices", 201, notice));
        get("/api/notices");
        get("/api/notices/pinned");
        get("/api/notices/{id}", noticeId);
        patch("/api/notices/{id}", notice, noticeId);
        delete200("/api/notices/{id}", noticeId);

        String handover = "{\"category\":\"OUTBOUND\",\"title\":\"인계\",\"content\":\"내용\",\"outboundOrderId\":"
                + orderId + "}";
        long handoverId = dataId(post("/api/handovers", 201, handover));
        long commentId = dataId(post("/api/handovers/{id}/comments", 201, "{\"content\":\"확인\"}", handoverId));
        get("/api/handovers");
        get("/api/handovers/{id}", handoverId);
        patch("/api/handovers/{id}", handover, handoverId);
        patch("/api/handovers/{id}/status", "{\"status\":\"DONE\"}", handoverId);
        patch("/api/handovers/{id}/comments/{commentId}", "{\"content\":\"수정\"}", handoverId, commentId);
        delete200("/api/handovers/{id}/comments/{commentId}", handoverId, commentId);
        delete200("/api/handovers/{id}", handoverId);
    }

    // 조직 가입 → 로그인·재발급·로그아웃, 테스트 조직의 직원 관리
    private void accountFlow() throws Exception {
        post("/api/organizations", 201, "{\"loginId\":\"schema-admin\",\"password\":\"test1234\","
                + "\"name\":\"관리자\",\"organizationName\":\"새 조직\"}");
        String token = postForRefreshToken("/api/auth/login",
                "{\"loginId\":\"schema-admin\",\"password\":\"test1234\"}");
        String rotated = postForRefreshToken("/api/auth/refresh", "{\"refreshToken\":\"" + token + "\"}");
        assertThat(rotated).isNotEqualTo(token);
        post("/api/auth/logout", 200, "{\"refreshToken\":\"" + rotated + "\"}");

        get("/api/users/me");
        long staffId = dataId(post("/api/users", 201, "{\"loginId\":\"schema-staff\",\"password\":\"test1234\","
                + "\"name\":\"직원\",\"roleCodes\":[\"INBOUND_STAFF\"]}"));
        get("/api/users");
        patch("/api/users/{id}/roles", "{\"roleCodes\":[\"QUALITY_STAFF\"],\"adminPassword\":\"test1234\"}", staffId);
        patch("/api/users/{id}/status", "{\"status\":\"INACTIVE\",\"adminPassword\":\"test1234\"}", staffId);
    }

    // 인증 API는 응답 본문을 대조하고 다음 요청에 사용할 토큰은 헤더에서 읽는다.
    private String postForRefreshToken(String path, String body) throws Exception {
        entityManager.flush();
        entityManager.clear();
        var response = mockMvc.perform(request(HttpMethod.POST, path)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse();
        calls.add(new Call(HttpMethod.POST, path, 200, objectMapper.readTree(response.getContentAsString(StandardCharsets.UTF_8))));
        String token = response.getHeader("Refresh-Token");
        assertThat(token).isNotBlank();
        return token;
    }

    // 요금제 조회 → 구독 → 해지 예약·철회 → 결제 내역 → 환불, 웹훅
    private void subscriptionFlow() throws Exception {
        JsonNode plan = get("/api/subscription-plans").path("data").get(0);
        BigDecimal price = new BigDecimal(plan.path("monthlyPrice").asString());
        AtomicBoolean cancelled = new AtomicBoolean();
        given(portOnePaymentGateway.getBillingKeyDetails(anyString()))
                .willReturn(new PortOnePaymentGateway.BillingKeyDetails("테스트 카드"));
        given(portOnePaymentGateway.getPayment(anyString())).willAnswer(invocation ->
                new PortOnePaymentGateway.PaymentDetails(invocation.getArgument(0),
                        cancelled.get() ? "CANCELLED" : "PAID", price, LocalDateTime.now()));
        given(portOnePaymentGateway.cancelPayment(anyString(), anyString(), anyString())).willAnswer(invocation -> {
            cancelled.set(true);
            return new PortOnePaymentGateway.CancellationDetails("SUCCEEDED");
        });

        long subscriptionId = dataId(post("/api/subscriptions", 201,
                "{\"planId\":" + plan.path("id").asLong() + ",\"billingKey\":\"test-billing-key\"}"));
        get("/api/subscriptions/current");
        post("/api/subscriptions/{subscriptionId}/cancel", 200, null, subscriptionId);
        post("/api/subscriptions/{subscriptionId}/resume", 200, null, subscriptionId);
        // 연체 상태에서 결제수단 변경 API 응답을 검증한다.
        Subscription subscription = entityManager.find(Subscription.class, subscriptionId);
        var periodStart = subscription.getCurrentPeriodStart();

        subscription.markPastDue(LocalDateTime.now().plusDays(1));

        patch(
                "/api/subscriptions/{subscriptionId}/billing-key",
                "{\"billingKey\":\"test-billing-key-replacement\"}",
                subscriptionId
        );

// 이후 환불 테스트를 위해 활성 상태로 복구한다.
        Subscription updated = entityManager.find(Subscription.class, subscriptionId);
        updated.completeRenewal(periodStart);
        long paymentId = get("/api/payments").path("data").path("content").get(0).path("id").asLong();
        post("/api/payments/{paymentId}/refund", 200, "{\"reason\":\"테스트 환불\"}", paymentId);

        given(portOneWebhookVerifier.verify(anyString(), any(HttpHeaders.class))).willReturn(true);
        post("/api/payments/webhook", 200, "{}");
    }

    // 상태 확인, AI 도우미, 감사 로그
    private void etcFlow() throws Exception {
        get("/api/health");
        given(assistantService.ask(any(), any(), any())).willReturn(new AssistantRes.MessageDto(
                "c1", AssistantResponseType.values()[0],
                List.of(new AssistantRes.ChangeDto("name", "이전", "이후")), "답변", List.of("문서"), "경고"));
        post("/api/assistant/messages", 200, "{\"message\":\"안녕\",\"screenId\":\"s1\",\"fields\":[]}");
        get("/api/assistant/sources");

        // 감사 로그는 커밋 후에 남으므로 롤백하는 테스트에서는 직접 저장한다
        auditLogRepository.save(AuditLog.create(organizationRepository.findById(organization.getId()).orElseThrow(),
                userRepository.findById(userId).orElseThrow(), "TEST", "Test", 1L, "대조용", LocalDateTime.now()));
        get("/api/audit-logs");
    }

    // ---------- 호출 ----------

    private JsonNode get(String path, Object... pathVars) throws Exception {
        return call(HttpMethod.GET, path, path, 200, null, pathVars);
    }

    // 쿼리 문자열이 있는 조회: 실제 요청 주소와 명세 경로가 다르다
    private JsonNode getAt(String url, String specPath, Object... pathVars) throws Exception {
        return call(HttpMethod.GET, url, specPath, 200, null, pathVars);
    }

    private JsonNode post(String path, int status, String content, Object... pathVars) throws Exception {
        return call(HttpMethod.POST, path, path, status, content, pathVars);
    }

    private JsonNode patch(String path, String content, Object... pathVars) throws Exception {
        return call(HttpMethod.PATCH, path, path, 200, content, pathVars);
    }

    // 기준 정보 삭제는 204, 게시판 삭제는 200
    private void delete(String path, Object... pathVars) throws Exception {
        call(HttpMethod.DELETE, path, path, 204, null, pathVars);
    }

    private void delete200(String path, Object... pathVars) throws Exception {
        call(HttpMethod.DELETE, path, path, 200, null, pathVars);
    }

    private JsonNode call(HttpMethod method, String url, String specPath, int expectedStatus, String content,
                          Object... pathVars) throws Exception {
        // 앞서 저장한 값이 요청에서 DB 기준으로 읽히게 한다
        entityManager.flush();
        entityManager.clear();
        var builder = request(method, url, pathVars);
        if (method == HttpMethod.POST
                && specPath.equals("/api/inventory/disposal-requests")) {
            builder.header("Idempotency-Key", java.util.UUID.randomUUID().toString());
        }
        // 반품 처리 API의 필수 헤더
        if (method == HttpMethod.POST && specPath.startsWith("/api/returns/")) {
            builder.header("Idempotency-Key", java.util.UUID.randomUUID().toString());
        }
        if (content != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(content);
        }
        var response = mockMvc.perform(builder).andReturn().getResponse();
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(response.getStatus()).as(method + " " + url + " " + body).isEqualTo(expectedStatus);
        JsonNode json = objectMapper.readTree(body);
        calls.add(new Call(method, specPath, expectedStatus, json));
        return json;
    }

    private long dataId(JsonNode body) {
        return body.path("data").path("id").asLong();
    }

    private InventoryLot saveLot(String lotNumber, LocalDate expirationDate) {
        return inventoryLotRepository.save(InventoryLot.builder()
                .product(productRepository.findById(product.getId()).orElseThrow())
                .lotNumber(lotNumber)
                .manufacturedDate(LocalDate.now().minusDays(1))
                .expirationDate(expirationDate)
                .build());
    }

    private JsonNode newOrder(int quantity) throws Exception {
        return post("/api/outbound-orders", 201, "{\"requestedDate\":\"" + LocalDateTime.now().plusDays(7)
                + "\",\"customerId\":" + customer.getId() + ",\"lines\":[{\"productId\":" + product.getId()
                + ",\"requestedQuantity\":" + quantity + "}]}").path("data");
    }

    // 새 출고 요청을 할당하고 피킹을 시작한 작업
    private PickingTask startedTask(int quantity) throws Exception {
        long id = newOrder(quantity).path("id").asLong();
        post("/api/outbound-orders/{id}/allocate", 200, null, id);
        Long taskId = pickingRepository.findByOutboundOrderId(id).orElseThrow().getId();
        post("/api/picking-tasks/{id}/start", 200, null, taskId);
        return pickingRepository.findById(taskId).orElseThrow();
    }

    private String lineJson(PickingLine line, int quantity, String shortReason) {
        return "{\"pickingLineId\":" + line.getId() + ",\"quantity\":" + quantity + ",\"shortReason\":"
                + (shortReason == null ? "null" : "\"" + shortReason + "\"") + "}";
    }

    // ---------- 비교 ----------

    // 객체는 필드 이름 집합을, 배열은 첫 항목을 스키마와 재귀로 비교한다.
    private void compare(JsonNode docs, JsonNode rawSchema, JsonNode actual, String where, TreeSet<String> differences) {
        JsonNode schema = resolve(docs, rawSchema);
        if (actual.isArray()) {
            if (actual.size() > 0) {
                compare(docs, schema.path("items"), actual.get(0), where + "[]", differences);
            } else if (!EMPTY_ALLOWED.contains(where)) {
                differences.add(where + " 목록이 비어 비교하지 못했다");
            }
            return;
        }
        if (!actual.isObject() || !schema.has("properties")) {
            return;
        }
        TreeSet<String> actualNames = names(actual);
        TreeSet<String> schemaNames = names(schema.path("properties"));
        if (!actualNames.equals(schemaNames)) {
            TreeSet<String> onlyActual = new TreeSet<>(actualNames);
            onlyActual.removeAll(schemaNames);
            TreeSet<String> onlySchema = new TreeSet<>(schemaNames);
            onlySchema.removeAll(actualNames);
            onlySchema.removeIf(name -> OMITTED_WHEN_NULL.contains(where + " " + name));
            if (!onlyActual.isEmpty() || !onlySchema.isEmpty()) {
                differences.add(where + " 응답에만 " + onlyActual + " 스키마에만 " + onlySchema);
            }
        }
        for (String name : actualNames) {
            if (schemaNames.contains(name)) {
                compare(docs, schema.path("properties").path(name), actual.path(name), where + "." + name, differences);
            }
        }
    }

    // $ref가 있으면 components/schemas의 실제 스키마로 바꾼다
    private JsonNode resolve(JsonNode docs, JsonNode schema) {
        String ref = schema.path("$ref").asString("");
        if (ref.startsWith(SCHEMA_PREFIX)) {
            return docs.path("components").path("schemas").path(ref.substring(SCHEMA_PREFIX.length()));
        }
        return schema;
    }

    private TreeSet<String> names(JsonNode node) {
        TreeSet<String> names = new TreeSet<>();
        node.propertyNames().forEach(names::add);
        return names;
    }

    private void disposalFlow() throws Exception {
        long warehouseId = dataId(post(
                "/api/warehouses", 201,
                "{\"code\":\"WH-DISPOSAL\",\"name\":\"폐기 테스트 창고\"}"
        ));

        long locationId = dataId(post(
                "/api/warehouses/{id}/locations", 201,
                "{\"code\":\"D-01\",\"storageType\":\"CHILLED\",\"capacity\":100}",
                warehouseId
        ));

        var location = storageLocationRepository.findById(locationId)
                .orElseThrow();

        location.increaseUsedCapacity(5);

        var lot = inventoryLotRepository.save(InventoryLot.builder()
                .product(product)
                .lotNumber("LOT-SCHEMA-DISPOSAL")
                .manufacturedDate(LocalDate.now().minusYears(1))
                .expirationDate(LocalDate.now().minusDays(1))
                .build());

        var balance = InventoryBalance.builder()
                .inventoryLot(lot)
                .storageLocation(location)
                .build();

        balance.increaseAvailable(5);
        balance = inventoryBalanceRepository.save(balance);

        String createBody = """
            {
              "inventoryBalanceId": %d,
              "quantity": 5,
              "reason": "유통기한 만료"
            }
            """.formatted(balance.getId());

        String base = "/api/inventory/disposal-requests";

        // 요청 생성 후 반려
        long rejectedId = dataId(post(base, 201, createBody));

        post(
                base + "/{id}/reject",
                200,
                "{\"reason\":\"재확인 필요\"}",
                rejectedId
        );

        // 새 요청 생성 후 승인 및 폐기
        long requestId = dataId(post(base, 201, createBody));

        post(base + "/{id}/approve", 200, null, requestId);

        post(
                base + "/{id}/process",
                200,
                "{\"quantity\":5}",
                requestId
        );

        // 상세 및 목록 조회
        get(base + "/{id}", requestId);
        get(base);
    }
}
