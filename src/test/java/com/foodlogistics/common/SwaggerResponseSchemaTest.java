package com.foodlogistics.common;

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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Swagger 응답 스키마의 필드가 실제 응답 JSON의 필드와 같은지 확인한다. (#14 14-1 ③)
// 출고 흐름(등록 조회 → 할당 → 피킹 → 검수 → 확정)의 C 파트 API 응답을 호출해 중첩 객체와 목록 항목까지 비교한다.
// /v3/api-docs는 local 프로필에서만 열리므로 local 프로필로 띄운다.
// 다른 파트 API는 같은 방식으로 CASE 호출을 추가해 넓힌다.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:schematestdb",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@Import({AllocationTestConfig.class, ShipmentTestConfig.class})
@Transactional
class SwaggerResponseSchemaTest {

    private static final String SCHEMA_PREFIX = "#/components/schemas/";

    // 스키마에는 있지만 값이 null이면 응답에서 빠지는 필드(NON_NULL), 키는 "위치 필드"
    private static final java.util.Set<String> OMITTED_WHEN_NULL = java.util.Set.of(
            "GET /api/outbound-orders.data.content[].lines[] availableQuantity"
    );

    // 호출한 API 한 건: 메서드, 명세 경로, 상태, 실제 응답
    private record Call(HttpMethod method, String specPath, int status, JsonNode body) {
    }

    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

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
    PickingRepository pickingRepository;
    @Autowired
    FakeAllocationStockPort allocationStock;

    private Product product;
    private Long orderId;

    @BeforeEach
    void setUp() {
        allocationStock.reset();
        Organization organization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "스키마 대조 조직"));
        product = productRepository.save(Product.builder()
                .organization(organization).sku("SKU-SCHEMA").name("스키마 상품").storageType(StorageType.CHILLED).build());
        Customer customer = customerRepository.save(Customer.create(organization, "C-SCHEMA", "스키마 출고처", null));
        OutboundOrder order = OutboundOrder.create(organization, customer, LocalDateTime.now().plusDays(7));
        order.addLine(product, 10);
        orderId = outboundOrderRepository.save(order).getId();
        Long userId = userRepository.save(User.builder()
                .loginId("schema-" + organization.getId())
                .encodedPassword("test-hash")
                .name("스키마 대조 테스트")
                .organization(organization)
                .build()).getId();

        JwtPrincipal principal = new JwtPrincipal(userId, organization.getId(), "schema-tester",
                List.of(new SimpleGrantedAuthority("ROLE_OUTBOUND_STAFF")));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    @Test
    void 출고_흐름_API_응답의_필드가_Swagger_스키마와_같다() throws Exception {
        allocationStock.addLot(1, 1, product.getId(), LocalDate.now().plusDays(100), 6);
        allocationStock.addLot(2, 2, product.getId(), LocalDate.now().plusDays(200), 4);

        List<Call> calls = new ArrayList<>();
        calls.add(call(HttpMethod.GET, "/api/outbound-orders/{id}", 200, null, orderId));
        calls.add(call(HttpMethod.GET, "/api/outbound-orders", 200, null));
        calls.add(call(HttpMethod.GET, "/api/outbound-orders/summary", 200, null));
        calls.add(call(HttpMethod.GET, "/api/outbound-orders/{id}/stock-check", 200, null, orderId));
        calls.add(call(HttpMethod.GET, "/api/customers", 200, null));
        calls.add(call(HttpMethod.POST, "/api/outbound-orders/{id}/allocate", 200, null, orderId));
        calls.add(call(HttpMethod.GET, "/api/outbound-orders/{id}/allocations", 200, null, orderId));
        calls.add(call(HttpMethod.GET, "/api/picking-tasks", 200, null));

        PickingTask task = pickingRepository.findByOutboundOrderId(orderId).orElseThrow();
        List<PickingLine> lines = new ArrayList<>(task.getLines());
        calls.add(call(HttpMethod.POST, "/api/picking-tasks/{id}/start", 200, null, task.getId()));
        calls.add(call(HttpMethod.POST, "/api/picking-tasks/{id}/complete", 200,
                "{\"lines\":[" + lineJson(lines.get(0), 6) + "," + lineJson(lines.get(1), 4) + "]}", task.getId()));
        calls.add(call(HttpMethod.POST, "/api/outbound-orders/{id}/inspection", 201,
                "{\"result\":\"PASSED\",\"reason\":null}", orderId));
        calls.add(call(HttpMethod.POST, "/api/outbound-orders/{id}/confirm", 200, null, orderId));

        JsonNode docs = objectMapper.readTree(
                mockMvc.perform(request(HttpMethod.GET, "/v3/api-docs")).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString());

        TreeSet<String> differences = new TreeSet<>();
        for (Call call : calls) {
            // 201은 ResponseEntity 상태가 동적이라 Swagger에 200으로만 나올 수 있어 2xx 첫 응답으로 대신한다
            JsonNode responses = docs.path("paths").path(call.specPath())
                    .path(call.method().name().toLowerCase()).path("responses");
            JsonNode content = responses.path(String.valueOf(call.status())).path("content");
            if (content.isMissingNode()) {
                content = responses.path("200").path("content");
            }
            if (content.isMissingNode()) {
                differences.add(call.method() + " " + call.specPath() + " Swagger에 " + call.status() + " 응답이 없다");
                continue;
            }
            JsonNode schema = content.values().iterator().next().path("schema");
            compare(docs, schema, call.body(), call.method() + " " + call.specPath(), differences);
        }

        assertThat(differences).as("실제 응답과 Swagger 스키마의 필드가 다른 곳").isEmpty();
    }

    // ---------- 호출 ----------

    private Call call(HttpMethod method, String specPath, int expectedStatus, String content, Object... pathVars)
            throws Exception {
        var builder = request(method, specPath, pathVars);
        if (content != null) {
            builder.contentType(MediaType.APPLICATION_JSON).content(content);
        }
        var response = mockMvc.perform(builder).andExpect(status().is(expectedStatus)).andReturn().getResponse();
        return new Call(method, specPath, expectedStatus, objectMapper.readTree(response.getContentAsString()));
    }

    private String lineJson(PickingLine line, int quantity) {
        return "{\"pickingLineId\":" + line.getId() + ",\"quantity\":" + quantity + ",\"shortReason\":null}";
    }

    // ---------- 비교 ----------

    // 객체는 필드 이름 집합을, 배열은 첫 항목을 스키마와 재귀로 비교한다.
    private void compare(JsonNode docs, JsonNode rawSchema, JsonNode actual, String where, TreeSet<String> differences) {
        JsonNode schema = resolve(docs, rawSchema);
        if (actual.isArray()) {
            if (actual.size() > 0) {
                compare(docs, schema.path("items"), actual.get(0), where + "[]", differences);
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
}
