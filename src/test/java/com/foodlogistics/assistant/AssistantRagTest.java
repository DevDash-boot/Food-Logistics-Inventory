package com.foodlogistics.assistant;

import com.foodlogistics.account.auth.JwtPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "wms.assistant.enabled=true")
@AutoConfigureMockMvc
class AssistantRagTest {

    @Autowired
    MockMvc mockMvc;

    @MockitoSpyBean
    OllamaChatModel chatModel;

    @MockitoBean
    AssistantDocSearch docSearch;

    @BeforeEach
    void setUp() {
        JwtPrincipal principal = new JwtPrincipal(1L, 1L, "rag-tester",
                List.of(new SimpleGrantedAuthority("ROLE_ORG_ADMIN")));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
        when(docSearch.search(anyString())).thenReturn(List.of(
                new Document("유통기한이 빠른 LOT 우선(FEFO) {id}", Map.of("source", "도메인-모델.md")),
                new Document("만료 상품 출고 금지", Map.of("source", "도메인-모델.md")),
                new Document("공지는 관리자만 작성", Map.of("source", "게시판.md"))));
    }

    private void modelAnswers(String json) {
        doReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(json)))))
                .when(chatModel).call(any(Prompt.class));
    }

    private ResultActions ask(String message) throws Exception {
        return mockMvc.perform(post("/api/assistant/messages").contentType(MediaType.APPLICATION_JSON).content("""
                {
                  "message": "%s",
                  "screenId": "test",
                  "fields": [{"fieldId":"quantity","label":"수량","type":"NUMBER","value":"10"}]
                }
                """.formatted(message))).andExpect(status().isOk());
    }

    @Test
    void 검색된_조각의_내용이_모델에_전달된다() throws Exception {
        modelAnswers("""
                {"type":"ANSWER","changes":[],"answer":"유통기한이 빠른 LOT부터입니다."}""");

        ask("어떤 LOT부터 나가?");

        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(captor.capture());
        String prompt = captor.getValue().getInstructions().stream()
                .map(Message::getText).collect(Collectors.joining("\n"));
        assertThat(prompt).contains("유통기한이 빠른 LOT 우선(FEFO) {id}", "만료 상품 출고 금지", "[도메인-모델.md]");
    }

    @Test
    void 답변에는_출처가_중복_없이_담긴다() throws Exception {
        modelAnswers("""
                {"type":"ANSWER","changes":[],"answer":"유통기한이 빠른 LOT부터입니다."}""");

        ask("어떤 LOT부터 나가?")
                .andExpect(jsonPath("$.data.sources").value(contains("도메인-모델.md", "게시판.md")));
    }

    @Test
    void 변경안_응답에는_출처가_없다() throws Exception {
        modelAnswers("""
                {"type":"CHANGE","changes":[{"fieldId":"quantity","after":"20"}],"answer":null}""");

        ask("수량 20으로 바꿔줘")
                .andExpect(jsonPath("$.data.type").value("CHANGE"))
                .andExpect(jsonPath("$.data.sources").isEmpty());
    }

    @Test
    // 가짜 임베딩 모델로 진짜 저장소를 만들어 두 번 색인한다
    void 재색인해도_조각이_중복되지_않는다() {
        EmbeddingModel fake = new EmbeddingModel() {
            @Override
            public EmbeddingResponse call(EmbeddingRequest request) {
                List<Embedding> result = new ArrayList<>();
                for (int i = 0; i < request.getInstructions().size(); i++) {
                    result.add(new Embedding(new float[]{1f, 1f}, i));
                }
                return new EmbeddingResponse(result);
            }

            @Override
            public float[] embed(Document document) {
                return new float[]{1f, 1f};
            }
        };
        AssistantRagConfig config = new AssistantRagConfig();
        VectorStore store = config.vectorStore(fake);
        SearchRequest all = SearchRequest.builder().query("전체").topK(10000).build();
        int first = store.similaritySearch(all).size();

        int reloaded = config.reload();

        assertThat(first).isPositive();
        assertThat(reloaded).isEqualTo(first);
        assertThat(store.similaritySearch(all)).hasSize(first);
    }

    @Test
    void RAG가_꺼져_있으면_검색_결과는_빈_리스트다() {
        @SuppressWarnings("unchecked")
        ObjectProvider<VectorStore> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);

        assertThat(new AssistantDocSearch(provider).search("반품")).isEmpty();
    }
}
