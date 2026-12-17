package com.foodlogistics.assistant;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 키와 비밀 값이 모델, 응답, 로그로 새지 않는지 확인한다. 로컬 모델은 API 키가 없으므로 이 앱이 가진 비밀 값으로 검사한다
@SpringBootTest(properties = {
        "wms.assistant.enabled=true",
        "jwt.secret=" + AssistantSecretExposureTest.JWT_SECRET,
        "portone.api-secret=" + AssistantSecretExposureTest.PORTONE_SECRET
})
@AutoConfigureMockMvc
@Transactional
@ExtendWith(OutputCaptureExtension.class)
class AssistantSecretExposureTest {

    static final String JWT_SECRET = "canary-jwt-secret-must-never-appear-0123456789";
    static final String PORTONE_SECRET = "canary-portone-secret-must-never-appear";
    private static final String PASSWORD = "CanaryPassword30";

    @Autowired
    MockMvc mockMvc;

    @MockitoSpyBean
    OllamaChatModel chatModel;

    private String authorization;

    @BeforeEach
    void setUp() throws Exception {
        mockMvc.perform(post("/api/organizations").contentType(MediaType.APPLICATION_JSON).content("""
                        {"loginId":"secret-tester","password":"%s","name":"tester","organizationName":"secret-test"}
                        """.formatted(PASSWORD)))
                .andExpect(status().isCreated());
        String token = mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                        {"loginId":"secret-tester","password":"%s"}
                        """.formatted(PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader("Authorization");
        authorization = token.startsWith("Bearer") ? token : "Bearer " + token;
    }

    private MvcResult ask() throws Exception {
        return mockMvc.perform(post("/api/assistant/messages")
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"message":"수량 20으로 바꿔줘","screenId":"test",
                                 "fields":[{"fieldId":"quantity","label":"수량","type":"NUMBER","value":"10"}]}"""))
                .andReturn();
    }

    private List<String> secrets() {
        return List.of(JWT_SECRET, PORTONE_SECRET, PASSWORD, authorization.replace("Bearer", "").trim());
    }

    @Test
    void 모델에_보내는_내용에_비밀_값이_없다() throws Exception {
        doReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("""
                {"type":"CHANGE","changes":[{"fieldId":"quantity","after":"20"}],"answer":null}""")))))
                .when(chatModel).call(any(Prompt.class));

        assertThat(ask().getResponse().getStatus()).isEqualTo(200);

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        String sent = captor.getValue().getInstructions().stream()
                .map(Message::getText).reduce("", (a, b) -> a + b) + captor.getValue().getOptions();
        assertThat(sent).contains("수량 20으로 바꿔줘").doesNotContain(secrets());
    }

    @Test
    void 정상_응답과_로그에_비밀_값이_없다(CapturedOutput output) throws Exception {
        doReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("""
                {"type":"CHANGE","changes":[{"fieldId":"quantity","after":"20"}],"answer":null}""")))))
                .when(chatModel).call(any(Prompt.class));

        String body = ask().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(body).doesNotContain(secrets());
        assertThat(output.getAll()).doesNotContain(secrets());
    }

    @Test
    void 모델_호출이_실패해도_응답과_로그에_비밀_값이_없다(CapturedOutput output) throws Exception {
        doThrow(new RuntimeException("model is down")).when(chatModel).call(any(Prompt.class));

        MvcResult result = ask();

        assertThat(result.getResponse().getStatus()).isEqualTo(503);
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .doesNotContain(secrets()).doesNotContain("model is down");
        assertThat(output.getAll()).contains("AI 호출 실패").doesNotContain(secrets());
    }
}
