package com.foodlogistics.assistant;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.exception.ApiException;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.session.SessionRepository;
import tools.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Clock;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// AI 도우미 API 테스트. 모델 호출만 가짜로 바꾸므로 Ollama 없이 돈다. (#30)
@SpringBootTest(properties = "wms.assistant.enabled=true")
@AutoConfigureMockMvc
class AssistantControllerTest {

    private static final String URL = "/api/assistant/messages";
    private static final String CHANGE_QUANTITY = """
            {"type":"CHANGE","changes":[{"fieldId":"quantity","after":"20"}],"answer":null}
            """;

    @Autowired
    MockMvc mockMvc;

    @MockitoSpyBean
    OllamaChatModel chatModel;

    @Autowired
    ChatClient.Builder chatClientBuilder;
    @Autowired
    ObjectMapper objectMapper;
    @Autowired
    AssistantChangeValidator validator;
    @Autowired
    AssistantDocSearch docSearch;
    @Autowired
    AssistantOutboundTools outboundTools;
    @Autowired
    SessionRepository sessionRepository;

    @BeforeEach
    void setUp() {
        login(1L);
        modelAnswers(CHANGE_QUANTITY);
    }

    private void login(long userId) {
        login(userId, "ROLE_ORG_ADMIN");
    }

    private void login(long userId, String role) {
        JwtPrincipal principal = new JwtPrincipal(userId, 1L, "ai-tester-" + userId,
                List.of(new SimpleGrantedAuthority(role)));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    // 모델이 이 문자열로 답한 것처럼 만든다
    private void modelAnswers(String json) {
        doReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(json)))))
                .when(chatModel).call(any(Prompt.class));
    }

    private ResultActions ask(String message, String conversationId) throws Exception {
        String id = conversationId == null ? "null" : "\"" + conversationId + "\"";
        return mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {
                  "message": "%s",
                  "conversationId": %s,
                  "screenId": "test",
                  "fields": [{"fieldId":"quantity","label":"수량","type":"NUMBER","value":"10"}]
                }
                """.formatted(message, id)));
    }

    @Test
    void 대화_ID가_100자를_넘으면_400이다() throws Exception {
        ask("수량을 20으로", "a".repeat(101)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    private String startConversation(String message) throws Exception {
        String body = ask(message, null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.conversationId");
    }

    @Test
    void 로그인하지_않으면_401() throws Exception {
        mockMvc.perform(post(URL).with(anonymous()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void 메시지가_비어_있으면_400이고_모델을_부르지_않는다() throws Exception {
        ask("   ", null).andExpect(status().isBadRequest());

        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void 정상_호출이면_변경안과_새_대화_ID를_돌려준다() throws Exception {
        ask("수량 20으로 바꿔줘", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.conversationId").isNotEmpty())
                .andExpect(jsonPath("$.data.type").value("CHANGE"))
                .andExpect(jsonPath("$.data.changes[0].fieldId").value("quantity"))
                .andExpect(jsonPath("$.data.changes[0].before").value("10"))
                .andExpect(jsonPath("$.data.changes[0].after").value("20"))
                .andExpect(jsonPath("$.data.sources").isEmpty());
    }

    @Test
    void 모델_호출이_실패하면_503이고_내부_정보는_숨긴다() throws Exception {
        doThrow(new RuntimeException("Connection refused: localhost:11434"))
                .when(chatModel).call(any(Prompt.class));

        ask("수량 20으로 바꿔줘", null)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"))
                .andExpect(content().string(not(containsString("11434"))));
    }

    @Test
    void 내_대화_ID로는_이어갈_수_있다() throws Exception {
        String conversationId = startConversation("수량 20으로 바꿔줘");

        ask("아니 30으로", conversationId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.conversationId").value(conversationId));
    }

    @Test
    void 다른_사용자의_대화_ID는_403() throws Exception {
        String conversationId = startConversation("수량 20으로 바꿔줘");

        login(2L);

        ask("아니 30으로", conversationId).andExpect(status().isForbidden());
    }

    @Test
    void 발급한_적_없는_대화_ID는_403() throws Exception {
        ask("아니 30으로", "made-up-id").andExpect(status().isForbidden());
    }

    @Test
    void 같은_대화의_이전_지시가_모델에_함께_전달된다() throws Exception {
        String conversationId = startConversation("첫번째지시");

        ask("두번째지시", conversationId).andExpect(status().isOk());

        assertThat(lastPromptText(2)).contains("첫번째지시", "두번째지시");
    }

    @Test
    void 새_대화에는_이전_대화가_섞이지_않는다() throws Exception {
        startConversation("첫번째지시");

        startConversation("두번째지시");

        assertThat(lastPromptText(2)).contains("두번째지시").doesNotContain("첫번째지시");
    }

    @Test
    void 서버를_재시작해도_대화와_소유자가_남는다() throws Exception {
        String conversationId = startConversation("첫번째지시");
        AssistantService restarted = new AssistantService(chatClientBuilder.clone(), objectMapper, validator,
                docSearch, outboundTools, sessionRepository, Clock.system(ZoneId.of("Asia/Seoul")));
        AssistantReq.MessageDto req = new AssistantReq.MessageDto("두번째지시", conversationId, "test", List.of());

        restarted.ask(1L, 1L, req);

        assertThat(lastPromptText(2)).contains("첫번째지시", "두번째지시");
        assertThatThrownBy(() -> restarted.ask(2L, 1L, req)).isInstanceOf(ApiException.class);
    }

    @Test
    void 되물은_뒤_입력란_이름만_답하면_모델_없이_그_입력란의_변경안을_돌려준다() throws Exception {
        modelAnswers("""
                {"type":"CHANGE","changes":[{"fieldId":"in","after":"20"},{"fieldId":"out","after":"20"}],"answer":null}
                """);
        String body = askTwoFields("수량 20으로 바꿔줘", null)
                .andExpect(jsonPath("$.data.type").value("CLARIFY"))
                .andExpect(jsonPath("$.data.changes").isEmpty())
                .andReturn().getResponse().getContentAsString();
        String conversationId = JsonPath.read(body, "$.data.conversationId");

        askTwoFields("입고", conversationId)
                .andExpect(jsonPath("$.data.type").value("CHANGE"))
                .andExpect(jsonPath("$.data.changes.length()").value(1))
                .andExpect(jsonPath("$.data.changes[0].fieldId").value("in"))
                .andExpect(jsonPath("$.data.changes[0].after").value("20"));

        verify(chatModel, times(1)).call(any(Prompt.class));
    }

    @Test
    void 되물음에_말고라고_답하면_그_입력란을_바꾸지_않고_다시_묻는다() throws Exception {
        modelAnswers("""
                {"type":"CHANGE","changes":[{"fieldId":"in","after":"20"},{"fieldId":"out","after":"20"}],"answer":null}
                """);
        String body = askTwoFields("수량 20으로 바꿔줘", null)
                .andReturn().getResponse().getContentAsString();
        String conversationId = JsonPath.read(body, "$.data.conversationId");

        askTwoFields("입고 말고", conversationId)
                .andExpect(jsonPath("$.data.type").value("CLARIFY"))
                .andExpect(jsonPath("$.data.changes").isEmpty());
        askTwoFields("출고", conversationId)
                .andExpect(jsonPath("$.data.type").value("CHANGE"))
                .andExpect(jsonPath("$.data.changes.length()").value(1))
                .andExpect(jsonPath("$.data.changes[0].fieldId").value("out"))
                .andExpect(jsonPath("$.data.changes[0].after").value("20"));

        verify(chatModel, times(1)).call(any(Prompt.class));
    }

    @ParameterizedTest
    @CsvSource({"입고 말고 출고,out", "출고 말고 입고,in", "아니 출고,out"})
    void 되물음에_다른_쪽을_고르는_답이면_고른_입력란을_바꾼다(String reply, String fieldId) throws Exception {
        modelAnswers("""
                {"type":"CHANGE","changes":[{"fieldId":"in","after":"20"},{"fieldId":"out","after":"20"}],"answer":null}
                """);
        String body = askTwoFields("수량 20으로 바꿔줘", null)
                .andReturn().getResponse().getContentAsString();
        String conversationId = JsonPath.read(body, "$.data.conversationId");

        askTwoFields(reply, conversationId)
                .andExpect(jsonPath("$.data.type").value("CHANGE"))
                .andExpect(jsonPath("$.data.changes.length()").value(1))
                .andExpect(jsonPath("$.data.changes[0].fieldId").value(fieldId));

        verify(chatModel, times(1)).call(any(Prompt.class));
    }

    @Test
    void 모델이_스스로_되물어도_지시한_값을_기억한다() throws Exception {
        modelAnswers("""
                {"type":"CLARIFY","changes":[],"answer":"어느 입력란을 바꿀까요?"}
                """);
        String body = askTwoFields("수량을 0으로 바꿔줘", null)
                .andExpect(jsonPath("$.data.type").value("CLARIFY"))
                .andReturn().getResponse().getContentAsString();
        String conversationId = JsonPath.read(body, "$.data.conversationId");

        askTwoFields("출고", conversationId)
                .andExpect(jsonPath("$.data.type").value("CHANGE"))
                .andExpect(jsonPath("$.data.changes[0].fieldId").value("out"))
                .andExpect(jsonPath("$.data.changes[0].after").value("0"));

        verify(chatModel, times(1)).call(any(Prompt.class));
    }

    @Test
    void 모델이_제각각인_값을_내도_지시한_값을_기억한다() throws Exception {
        modelAnswers("""
                {"type":"CHANGE","changes":[{"fieldId":"in","after":"0"},{"fieldId":"out","after":"5"}],"answer":null}
                """);
        String body = askTwoFields("수량을 0으로 바꿔줘", null)
                .andExpect(jsonPath("$.data.type").value("CLARIFY"))
                .andReturn().getResponse().getContentAsString();
        String conversationId = JsonPath.read(body, "$.data.conversationId");

        askTwoFields("출고", conversationId)
                .andExpect(jsonPath("$.data.type").value("CHANGE"))
                .andExpect(jsonPath("$.data.changes[0].fieldId").value("out"))
                .andExpect(jsonPath("$.data.changes[0].after").value("0"));
    }

    private ResultActions askTwoFields(String message, String conversationId) throws Exception {
        String id = conversationId == null ? "null" : "\"" + conversationId + "\"";
        return mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                {
                  "message": "%s",
                  "conversationId": %s,
                  "screenId": "test",
                  "fields": [{"fieldId":"in","label":"입고 수량","type":"NUMBER","value":"10"},
                             {"fieldId":"out","label":"출고 수량","type":"NUMBER","value":"5"}]
                }
                """.formatted(message, id))).andExpect(status().isOk());
    }

    private String lastPromptText(int calls) {
        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(calls)).call(captor.capture());
        return captor.getValue().getInstructions().stream()
                .map(Message::getText)
                .reduce("", (a, b) -> a + "\n" + b);
    }

    @Test
    void RAG가_꺼져_있으면_문서_목록은_비어_있다() throws Exception {
        mockMvc.perform(get("/api/assistant/sources"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    void 관리자가_아니면_재색인은_403() throws Exception {
        login(1L, "ROLE_OUTBOUND_STAFF");

        mockMvc.perform(post("/api/assistant/index/reload")).andExpect(status().isForbidden());
    }

    @Test
    void RAG가_꺼져_있으면_재색인은_409() throws Exception {
        mockMvc.perform(post("/api/assistant/index/reload")).andExpect(status().isConflict());
    }

    @Test
    void 기능을_끄면_컨트롤러가_등록되지_않는다() {
        new ApplicationContextRunner()
                .withPropertyValues("wms.assistant.enabled=false")
                .withUserConfiguration(AssistantController.class, AssistantService.class,
                        AssistantChangeValidator.class)
                .run(context -> assertThat(context)
                        .doesNotHaveBean(AssistantController.class)
                        .doesNotHaveBean(AssistantService.class)
                        .doesNotHaveBean(AssistantChangeValidator.class));
    }

    @Test
    void 입력란의_값과_선택지_길이를_넘으면_400이고_모델을_부르지_않는다() throws Exception {
        askWithField("가".repeat(10_001), List.of()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        askWithField("", Collections.nCopies(501, "선택")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        askWithField("", List.of("가".repeat(201))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void 입력란의_값과_선택지가_한도와_같으면_받는다() throws Exception {
        askWithField("가".repeat(10_000), Collections.nCopies(500, "가".repeat(200)))
                .andExpect(status().isOk());
    }

    private ResultActions askWithField(String value, List<String> options) throws Exception {
        Map<String, Object> field = Map.of("fieldId", "quantity", "label", "수량", "type", "TEXT",
                "value", value, "options", options);
        return mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(
                objectMapper.writeValueAsString(Map.of("message", "수량을 20으로", "screenId", "test",
                        "fields", List.of(field)))));
    }
}
