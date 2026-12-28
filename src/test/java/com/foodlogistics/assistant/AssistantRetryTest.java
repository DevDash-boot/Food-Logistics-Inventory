package com.foodlogistics.assistant;

import com.foodlogistics.account.auth.JwtPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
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
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 대화 기록 삭제가 외래키 연쇄 삭제를 쓰므로 검사 유지
@SpringBootTest(properties = {"wms.assistant.enabled=true",
        "spring.datasource.hikari.connection-init-sql=SET REFERENTIAL_INTEGRITY TRUE"})
@AutoConfigureMockMvc
class AssistantRetryTest {

    private static final String UNKNOWN_TOOL = "No ToolCallback found for tool name: getStock";
    // Ollama가 모델의 깨진 도구 호출을 읽지 못할 때의 응답
    private static final String BROKEN_TOOL_XML =
            "500 - {\"error\":\"XML syntax error on line 4: element <function> closed by </parameter>\"}";
    private static final String GUIDE = "답을 만들지 못했습니다. 조회와 변경을 두 문장으로 나눠 다시 말해 주세요.";

    @Autowired
    MockMvc mockMvc;

    @MockitoSpyBean
    OllamaChatModel chatModel;

    @MockitoBean
    AssistantDocSearch docSearch;

    @BeforeEach
    void setUp() {
        JwtPrincipal principal = new JwtPrincipal(1L, 1L, "retry-tester",
                List.of(new SimpleGrantedAuthority("ROLE_ORG_ADMIN")));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
        when(docSearch.search(anyString())).thenReturn(List.of());
    }

    private static ChatResponse reply(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private static ChatResponse answer() {
        return reply("""
                {"type":"ANSWER","changes":[],"answer":"답입니다."}""");
    }

    private ResultActions ask() throws Exception {
        return mockMvc.perform(post("/api/assistant/messages").contentType(MediaType.APPLICATION_JSON).content("""
                {
                  "message": "도와줘",
                  "screenId": "test",
                  "fields": [{"fieldId":"quantity","label":"수량","type":"NUMBER","value":"10"}]
                }
                """));
    }

    @Test
    void 입력란이_없는_화면의_되묻기는_내부_용어를_보여_주지_않는다() throws Exception {
        doReturn(reply("""
                {"type":"CLARIFY","changes":[],"answer":"어떤 입력란 (fieldId) 을 바꿀까요?"}"""))
                .when(chatModel).call(any(Prompt.class));

        mockMvc.perform(post("/api/assistant/messages").contentType(MediaType.APPLICATION_JSON).content("""
                        {"message":"수량 20으로 바꿔줘","screenId":"/","fields":[]}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.type").value("CLARIFY"))
                .andExpect(jsonPath("$.data.answer").value("이 화면에는 바꿀 입력란이 없습니다."));
    }

    @Test
    void 없는_도구를_부르면_한_번_더_시도한다() throws Exception {
        doThrow(new IllegalStateException(UNKNOWN_TOOL)).doReturn(answer())
                .when(chatModel).call(any(Prompt.class));

        ask().andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answer").value("답입니다."));

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(captor.capture());
        // 두 번째 요청에 사용자 말이 중복되지 않는지 확인
        assertThat(captor.getAllValues().get(1).getInstructions())
                .filteredOn(message -> message.getMessageType() == MessageType.USER)
                .hasSize(1);
    }

    @Test
    void 응답_type을_도구로_부르면_도구_없이_다시_시도한다() throws Exception {
        doThrow(new IllegalStateException("No ToolCallback found for tool name: ANSWER")).doReturn(answer())
                .when(chatModel).call(any(Prompt.class));

        ask().andExpect(status().isOk());

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(captor.capture());
        assertThat(toolNames(captor.getAllValues().get(0))).isNotEmpty();
        assertThat(toolNames(captor.getAllValues().get(1))).isEmpty();
    }

    private static List<String> toolNames(Prompt prompt) {
        if (!(prompt.getOptions() instanceof ToolCallingChatOptions options) || options.getToolCallbacks() == null) {
            return List.of();
        }
        return options.getToolCallbacks().stream().map(callback -> callback.getToolDefinition().name()).toList();
    }

    @Test
    void JSON이_아닌_답은_한_번_더_시도한다() throws Exception {
        doReturn(reply("type=ANSWER, answer=답입니다.")).doReturn(answer())
                .when(chatModel).call(any(Prompt.class));

        ask().andExpect(status().isOk());

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel, times(2)).call(captor.capture());
        // 첫 시도의 잘못된 답이 대화에 남지 않는지 확인
        assertThat(captor.getAllValues().get(1).getInstructions())
                .filteredOn(message -> message.getMessageType() != MessageType.SYSTEM)
                .extracting(message -> message.getMessageType())
                .containsExactly(MessageType.USER);
    }

    @Test
    void 도구_호출_XML이_깨지면_한_번_더_시도한다() throws Exception {
        doThrow(new TransientAiException(BROKEN_TOOL_XML)).doReturn(answer())
                .when(chatModel).call(any(Prompt.class));

        ask().andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answer").value("답입니다."));

        verify(chatModel, times(2)).call(any(Prompt.class));
    }

    @Test
    void 두_번_모두_실패하면_안내_문구를_보낸다() throws Exception {
        doThrow(new IllegalStateException(UNKNOWN_TOOL)).when(chatModel).call(any(Prompt.class));

        ask().andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AI_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value(GUIDE));

        verify(chatModel, times(2)).call(any(Prompt.class));
    }

    @Test
    void 연결_실패는_다시_시도하지_않는다() throws Exception {
        doThrow(new IllegalStateException("Connection refused")).when(chatModel).call(any(Prompt.class));

        ask().andExpect(status().isServiceUnavailable());

        verify(chatModel, times(1)).call(any(Prompt.class));
    }
}
