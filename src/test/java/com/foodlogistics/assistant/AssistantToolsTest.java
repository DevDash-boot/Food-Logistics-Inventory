package com.foodlogistics.assistant;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.outbound.customer.Customer;
import com.foodlogistics.outbound.customer.CustomerRepository;
import com.foodlogistics.outbound.outboundOrder.OutboundOrderRes;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "wms.assistant.enabled=true")
@AutoConfigureMockMvc
@Transactional
class AssistantToolsTest {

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
                        {"requestedDate":"%s","customerId":%d,"lines":[{"productId":1,"requestedQuantity":20}]}
                        """.formatted(date, customerId)))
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
                .andExpect(jsonPath("$.data.id").value(result.getId()))
                .andExpect(jsonPath("$.data.status").value(result.getStatus().name()))
                .andExpect(jsonPath("$.data.customerName").value(result.getCustomerName()))
                .andExpect(jsonPath("$.data.lines[0].requestedQuantity")
                        .value(result.getLines().get(0).getRequestedQuantity()));
    }

    @Test
    void 다른_조직의_출고_요청은_조회되지_않는다() {
        Long other = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "다른 조직")).getId();

        assertThat(call(other, orderId)).isEqualTo("출고 요청을 찾을 수 없습니다.");
    }

    @Test
    void 조직_정보가_없는_사용자는_조회할_수_없다() {
        assertThat(tools.getOutboundOrder(orderId, new ToolContext(Map.of())))
                .isEqualTo("조직에 속한 사용자만 조회할 수 있습니다.");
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
