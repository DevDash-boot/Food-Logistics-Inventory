package com.foodlogistics.assistant;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.response.PageResponse;
import com.foodlogistics.inventory.domain.InventoryStatus;
import com.foodlogistics.inventory.domain.inventoryBalance.InventoryBalance;
import com.foodlogistics.inventory.domain.inventoryBalance.dto.InventoryBalanceResponse;
import com.foodlogistics.inventory.domain.inventoryLot.InventoryLot;
import com.foodlogistics.inventory.domain.storageLocation.StorageLocation;
import com.foodlogistics.inventory.domain.warehouse.Warehouse;
import jakarta.persistence.EntityManager;
import com.foodlogistics.inventory.domain.product.Product;
import com.foodlogistics.inventory.domain.product.ProductRepository;
import com.foodlogistics.inventory.domain.storageLocation.StorageType;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRes;
import com.foodlogistics.outbound.outboundOrder.OutboundStatus;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import com.foodlogistics.account.user.RoleCode;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "wms.assistant.enabled=true")
@org.springframework.context.annotation.Import(com.foodlogistics.outbound.outboundOrder.ShippableStockTestConfig.class)
@AutoConfigureMockMvc
@Transactional
class AssistantToolsTest {

    // 구독 접근 정책은 별도 테스트에서 확인하므로 여기서는 구독 서비스를 mock 처리한다.
    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    @Autowired
    MockMvc mockMvc;
    @Autowired
    AssistantOutboundTools tools;
    @Autowired
    OrganizationRepository organizationRepository;
    @Autowired
    CustomerRepository customerRepository;
    @Autowired
    UserRepository userRepository;
    @Autowired
    ProductRepository productRepository;
    @Autowired
    EntityManager entityManager;

    @MockitoSpyBean
    OllamaChatModel chatModel;

    private Long organizationId;
    private long orderId;

    @BeforeEach
    void setUp() throws Exception {
        Organization organization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "AI 조회 테스트 조직"));
        organizationId = organization.getId();
        Long customerId = customerRepository.save(Customer.create(organization, "AI001", "테스트 출고처", null)).getId();
        Long productId = productRepository.save(Product.builder()
                .status(InventoryStatus.ACTIVE)
                .organization(organization).sku("AI-SKU").name("AI 조회 테스트 상품").storageType(StorageType.CHILLED).build()).getId();
        User user = userRepository.save(User.builder()
                .loginId("ai-tool-tester")
                .encodedPassword("test-hash")
                .name("AI 조회 테스트 사용자")
                .organization(organization)
                .build());
        JwtPrincipal principal = new JwtPrincipal(user.getId(), organizationId, user.getLoginId(),
                List.of(new SimpleGrantedAuthority("ROLE_OUTBOUND_STAFF")));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));

        String date = LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(7).atTime(9, 0)
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"));
        String body = mockMvc.perform(post("/api/outbound-orders").contentType(MediaType.APPLICATION_JSON).content("""
                        {"requestedDate":"%s","customerId":%d,"lines":[{"productId":%d,"requestedQuantity":20}]}
                        """.formatted(date, customerId, productId)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        orderId = ((Number) JsonPath.read(body, "$.data.id")).longValue();
    }

    private Object call(Long organization, long id) {
        return tools.getOutboundOrder(id, new ToolContext(Map.of("organizationId", organization)));
    }

    @Test
    void 조회_결과가_업무_API_응답과_일치한다() throws Exception {
        OutboundOrderRes.OrderDto result = (OutboundOrderRes.OrderDto) call(organizationId, orderId);

        mockMvc.perform(get("/api/outbound-orders/" + orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(result.id()))
                .andExpect(jsonPath("$.data.status").value(result.status().name()))
                .andExpect(jsonPath("$.data.customerName").value(result.customerName()))
                .andExpect(jsonPath("$.data.lines[0].requestedQuantity")
                        .value(result.lines().get(0).requestedQuantity()));
    }

    @Test
    void 다른_조직의_출고_요청은_조회되지_않는다() {
        Long other = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "다른 조직")).getId();

        assertThat(call(other, orderId)).isEqualTo("출고 요청을 찾을 수 없습니다.");
    }

    @Test
    void 한_요청에서_조회는_세_번까지다() {
        ToolContext context = new ToolContext(Map.of("organizationId", organizationId,
                AssistantOutboundTools.CALL_COUNT, new java.util.concurrent.atomic.AtomicInteger()));
        for (int i = 0; i < AssistantOutboundTools.MAX_CALLS; i++) {
            assertThat(tools.getOutboundOrder(orderId, context)).isInstanceOf(OutboundOrderRes.OrderDto.class);
        }

        assertThat(tools.getOutboundOrder(orderId, context)).asString().contains("조회 횟수를 초과");
    }

    @Test
    void 조직_정보가_없는_사용자는_조회할_수_없다() {
        assertThat(tools.getOutboundOrder(orderId, new ToolContext(Map.of())))
                .isEqualTo("조직에 속한 사용자만 조회할 수 있습니다.");
    }

    @Test
    void 현황_요약은_로그인한_조직의_건수만_돌려준다() {
        Long other = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "다른 조직")).getId();

        assertThat(summary(organizationId).statusCounts().get(OutboundStatus.REQUESTED)).isEqualTo(1);
        assertThat(summary(other).statusCounts().get(OutboundStatus.REQUESTED)).isZero();
    }

    @Test
    void 피킹_조회_권한이_없으면_작업과_부족_사유를_알려_주지_않는다() {
        ToolContext context = new ToolContext(Map.of("organizationId", organizationId));

        assertThat(tools.getStalledPickingTasks(context)).isEqualTo("피킹 현황을 조회할 권한이 없습니다.");
        assertThat(tools.getShortReasons(context)).isEqualTo("피킹 현황을 조회할 권한이 없습니다.");
    }

    @Test
    void 피킹_조회_권한이_있으면_목록을_돌려준다() {
        ToolContext context = new ToolContext(Map.of("organizationId", organizationId,
                AssistantOutboundTools.CAN_VIEW_PICKING, true));

        assertThat(tools.getStalledPickingTasks(context)).isEqualTo(List.of());
        assertThat(tools.getShortReasons(context)).isEqualTo(List.of());
    }

    @Test
    void 조회_횟수_한도는_모든_도구가_함께_쓴다() {
        ToolContext context = new ToolContext(Map.of("organizationId", organizationId,
                AssistantOutboundTools.CAN_VIEW_PICKING, true,
                AssistantOutboundTools.CALL_COUNT, new java.util.concurrent.atomic.AtomicInteger()));
        tools.getOutboundSummary(context);
        tools.getStalledPickingTasks(context);
        tools.getShortReasons(context);

        assertThat(tools.getOutboundOrder(orderId, context)).asString().contains("조회 횟수를 초과");
        assertThat(tools.getOutboundSummary(context)).asString().contains("조회 횟수를 초과");
    }

    // 오늘 만료되는 가용 수량 7의 재고 한 건
    private void stock(String lotNumber) {
        Organization organization = organizationRepository.findById(organizationId).orElseThrow();
        Product product = productRepository.save(Product.builder()
                .organization(organization).sku("AI-STOCK").name("AI 재고 상품").storageType(StorageType.AMBIENT).build());
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
        InventoryLot lot = persist(new InventoryLot(product, lotNumber, today.minusDays(10), today));
        Warehouse warehouse = persist(Warehouse.builder().organization(organization).code("AI-W").name("AI 창고").build());
        StorageLocation location = persist(StorageLocation.builder().warehouse(warehouse).code("A-01")
                .capacity(100).storageType(StorageType.AMBIENT).build());
        InventoryBalance balance = persist(InventoryBalance.builder().inventoryLot(lot).storageLocation(location).build());
        entityManager.createQuery("update InventoryBalance b set b.availableQuantity = 7 where b.id = :id")
                .setParameter("id", balance.getId()).executeUpdate();
        entityManager.flush();
        entityManager.clear();
    }

    private <T> T persist(T entity) {
        entityManager.persist(entity);
        return entity;
    }

    private ToolContext organizationContext(Long organization) {
        return new ToolContext(Map.of("organizationId", organization));
    }

    @Test
    void 유통기한_임박_재고는_내_조직_것만_조회한다() {
        stock("LOT-AI-1");

        assertThat(expiring(organizationId).content()).singleElement()
                .satisfies(item -> {
                    assertThat(item.lotNumber()).isEqualTo("LOT-AI-1");
                    assertThat(item.availableQuantity()).isEqualTo(7);
                });
        assertThat(expiring(organizationId + 1000).content()).isEmpty();
    }

    @SuppressWarnings("unchecked")
    private PageResponse<InventoryBalanceResponse.ListItem> expiring(Long organization) {
        return (PageResponse<InventoryBalanceResponse.ListItem>)
                tools.getExpiringInventory(organizationContext(organization));
    }

    // 피킹 권한 없이도 조회 가능
    @Test
    void LOT_번호로_재고를_조회한다() {
        stock("LOT-AI-1");

        InventoryBalanceResponse.LotDetail result = (InventoryBalanceResponse.LotDetail)
                tools.getLotStock("LOT-AI-1", organizationContext(organizationId));

        assertThat(result.availableQuantity()).isEqualTo(7);
        assertThat(result.locations()).hasSize(1);
    }

    @Test
    void 없거나_남의_조직인_LOT는_안내_문구를_준다() {
        stock("LOT-AI-1");

        assertThat(tools.getLotStock("LOT-NONE", organizationContext(organizationId)))
                .isEqualTo("해당 LOT를 찾을 수 없습니다.");
        assertThat(tools.getLotStock("LOT-AI-1", organizationContext(organizationId + 1000)))
                .isEqualTo("해당 LOT를 찾을 수 없습니다.");
    }

    @ParameterizedTest
    @CsvSource({"LOT-AI-1 재고 알려줘,가용 7", "유통기한 임박 재고 알려줘,LOT-AI-1"})
    void 재고_질문은_모델을_부르지_않고_서버가_답한다(String message, String expected) throws Exception {
        stock("LOT-AI-1");

        mockMvc.perform(post("/api/assistant/messages").contentType(MediaType.APPLICATION_JSON).content("""
                        {"message":"%s","screenId":"test","fields":[]}""".formatted(message)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.type").value("ANSWER"))
                .andExpect(jsonPath("$.data.answer").value(containsString(expected)));

        verify(chatModel, times(0)).call(any(Prompt.class));
    }

    private OutboundOrderRes.SummaryDto summary(Long organization) {
        return (OutboundOrderRes.SummaryDto) tools.getOutboundSummary(
                new ToolContext(Map.of("organizationId", organization)));
    }

    // 조회 권한은 업무 API와 같아야 한다. 출고 요청 GET이 되는 역할은 AI로도 조회되고, 그 밖의 경로는 없다
    @ParameterizedTest
    @EnumSource(RoleCode.class)
    void 업무_API로_조회할_수_있는_역할은_AI로도_조회할_수_있다(RoleCode role) throws Exception {
        loginAs(role);
        mockMvc.perform(get("/api/outbound-orders/" + orderId)).andExpect(status().isOk());
        modelCallsLookupTool();

        mockMvc.perform(post("/api/assistant/messages").contentType(MediaType.APPLICATION_JSON).content("""
                        {"message":"출고 요청 상태 알려줘","screenId":"test","fields":[]}"""))
                .andExpect(status().isOk());

        assertThat(toolResultSentToModel()).contains("테스트 출고처");
    }

    @Test
    void 로그인하지_않으면_업무_API와_AI_둘_다_조회할_수_없다() throws Exception {
        TestSecurityContextHolder.clearContext();

        mockMvc.perform(get("/api/outbound-orders/" + orderId)).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/assistant/messages").contentType(MediaType.APPLICATION_JSON).content("""
                        {"message":"출고 요청 상태 알려줘","screenId":"test","fields":[]}"""))
                .andExpect(status().isUnauthorized());

        verify(chatModel, times(0)).call(any(Prompt.class));
    }

    private void loginAs(RoleCode role) {
        User user = userRepository.findAll().stream()
                .filter(u -> "ai-tool-tester".equals(u.getLoginId())).findFirst().orElseThrow();
        JwtPrincipal principal = new JwtPrincipal(user.getId(), organizationId, user.getLoginId(),
                List.of(new SimpleGrantedAuthority("ROLE_" + role.name())));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    // 모델이 먼저 조회 도구를 부르고, 그 결과를 받은 뒤 답하는 것처럼 만든다
    private void modelCallsLookupTool() {
        AssistantMessage toolRequest = AssistantMessage.builder()
                .content("")
                .toolCalls(List.of(new AssistantMessage.ToolCall("call-1", "function", "getOutboundOrder",
                        "{\"orderId\":" + orderId + "}")))
                .build();
        doReturn(new ChatResponse(List.of(new Generation(toolRequest))),
                new ChatResponse(List.of(new Generation(new AssistantMessage("""
                        {"type":"ANSWER","changes":[],"answer":"요청 상태입니다."}""")))))
                .when(chatModel).call(any(Prompt.class));
    }

    private String toolResultSentToModel() {
        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(captor.capture());
        return captor.getValue().getInstructions().stream()
                .filter(ToolResponseMessage.class::isInstance)
                .map(ToolResponseMessage.class::cast)
                .flatMap(message -> message.getResponses().stream())
                .map(ToolResponseMessage.ToolResponse::responseData)
                .findFirst().orElse("");
    }

    @Test
    void 모델이_도구를_부르지_않고_말만_하면_서버가_조회해서_답한다() throws Exception {
        modelOnlyTalks();

        mockMvc.perform(post("/api/assistant/messages").contentType(MediaType.APPLICATION_JSON).content("""
                        {"message":"%d번 출고 요청 상태는?","screenId":"test","fields":[]}""".formatted(orderId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.type").value("ANSWER"))
                .andExpect(jsonPath("$.data.answer").value(org.hamcrest.Matchers.containsString("테스트 출고처")))
                .andExpect(jsonPath("$.data.answer").value(org.hamcrest.Matchers.containsString("REQUESTED")));
    }

    @Test
    void 서버가_대신_조회할_때도_다른_조직의_출고_요청은_보이지_않는다() throws Exception {
        Long other = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "다른 조직")).getId();
        JwtPrincipal outsider = new JwtPrincipal(999L, other, "outsider",
                List.of(new SimpleGrantedAuthority("ROLE_ORG_ADMIN")));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(outsider, null, outsider.authorities()));
        modelOnlyTalks();

        mockMvc.perform(post("/api/assistant/messages").contentType(MediaType.APPLICATION_JSON).content("""
                        {"message":"%d번 출고 요청의 출고처 이름 알려줘","screenId":"test","fields":[]}""".formatted(orderId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answer").value("출고 요청을 찾을 수 없습니다."));
    }

    @Test
    void 서버가_대신_한_답도_대화에_남아_다음_지시에_전달된다() throws Exception {
        modelOnlyTalks();
        String body = mockMvc.perform(post("/api/assistant/messages").contentType(MediaType.APPLICATION_JSON).content("""
                        {"message":"%d번 출고 요청 상태 알려줘","screenId":"test","fields":[]}""".formatted(orderId)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String conversationId = com.jayway.jsonpath.JsonPath.read(body, "$.data.conversationId");

        mockMvc.perform(post("/api/assistant/messages").contentType(MediaType.APPLICATION_JSON).content("""
                        {"message":"그 수량으로 바꿔줘","conversationId":"%s","screenId":"test","fields":[]}""".formatted(conversationId)))
                .andExpect(status().isOk());

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        // 조회 질문에서는 모델을 부르지 않으므로 호출은 두 번째 지시의 한 번뿐이다
        verify(chatModel, times(1)).call(captor.capture());
        assertThat(captor.getValue().getInstructions())
                .filteredOn(AssistantMessage.class::isInstance)
                .anySatisfy(message -> assertThat(message.getText()).contains("출고처: 테스트 출고처"));
    }

    private void modelOnlyTalks() {
        doReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("""
                {"type":"ANSWER","changes":[],"answer":"출고 요청을 확인하겠습니다."}""")))))
                .when(chatModel).call(any(Prompt.class));
    }

    @Test
    void AI가_조회해도_출고_요청은_바뀌지_않는다() throws Exception {
        String before = mockMvc.perform(get("/api/outbound-orders/" + orderId))
                .andReturn().getResponse().getContentAsString();
        AssistantMessage toolRequest = AssistantMessage.builder()
                .content("")
                .toolCalls(List.of(new AssistantMessage.ToolCall("call-1", "function", "getOutboundOrder",
                        "{\"orderId\":" + orderId + "}")))
                .build();
        doReturn(new ChatResponse(List.of(new Generation(toolRequest))),
                new ChatResponse(List.of(new Generation(new AssistantMessage("""
                        {"type":"ANSWER","changes":[],"answer":"요청 상태입니다."}""")))))
                .when(chatModel).call(any(Prompt.class));

        mockMvc.perform(post("/api/assistant/messages").contentType(MediaType.APPLICATION_JSON).content("""
                        {"message":"출고 요청 상태 알려줘","screenId":"test","fields":[]}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.type").value("ANSWER"));

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(captor.capture());
        String toolResult = captor.getValue().getInstructions().stream()
                .filter(ToolResponseMessage.class::isInstance)
                .map(ToolResponseMessage.class::cast)
                .flatMap(message -> message.getResponses().stream())
                .map(ToolResponseMessage.ToolResponse::responseData)
                .findFirst().orElse("");
        assertThat(toolResult).contains("테스트 출고처");

        String after = mockMvc.perform(get("/api/outbound-orders/" + orderId))
                .andReturn().getResponse().getContentAsString();
        assertThat((Object) JsonPath.read(after, "$.data")).isEqualTo(JsonPath.read(before, "$.data"));
    }
}
