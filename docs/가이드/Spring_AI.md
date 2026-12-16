# Spring AI 기본 정리 (식품 물류 WMS · 이슈 #30)

- 기준: Spring AI **2.1.0** 공식 레퍼런스, 프로젝트는 Spring Boot 4.1.3 · Java 21
- 작성일: 2026-12-14
- 모델: 로컬 **Ollama**
- 코드 예시는 문서를 바탕으로 프로젝트에 맞게 다시 쓴 것이며 **컴파일해 보지 않았다.** 막히면 각 절의 공식 문서를 확인한다.

---

## 0. 핵심 개념 요약

| 개념 | 한 줄 설명 | 우리 기능에서 |
|---|---|---|
| **LLM / Chat Model** | 글을 받아 글을 생성하는 모델 | 지시 해석, 답변 작성 |
| **Token** | 모델이 글을 처리하는 조각 단위 | 길수록 느려지고 컨텍스트 한도를 넘을 수 있음 |
| **Prompt** | 모델에 보내는 메시지 묶음 (system, user, assistant, tool) | 규칙 + 사용자 지시 |
| **ChatClient** | 모델을 호출하는 창구 (`RestClient`와 비슷한 fluent API) | 모든 기능의 출발점 |
| **Structured Output** | 모델 답을 Java 객체로 받기 | 입력 도우미의 변경안 |
| **Tool Calling** | 모델이 "이 메서드를 불러 달라"고 요청하면 앱이 실행 | 저장된 데이터 조회 |
| **Advisor** | 모델 호출 앞뒤에 끼워 넣는 처리 (interceptor와 비슷) | RAG, 대화 맥락 |
| **Embedding** | 문장의 뜻을 숫자 배열(벡터)로 바꾼 것 | 비슷한 문서 찾기 |
| **VectorStore** | 벡터를 저장하고 유사도로 검색 | 문서 조각 저장소 |
| **RAG** | 관련 문서를 찾아 프롬프트에 붙여 답하게 하기 | 운영 규칙 문서 질의 |
| **Session Memory** | 이전 대화를 저장했다가 다음 호출에 함께 보냄 | 되물음에 대한 후속 답 처리 |

**꼭 기억할 세 가지**

1. **모델은 기억하지 않는다.** 이전 대화가 필요하면 매번 다시 보내야 한다.
2. **모델은 실행하지 않는다.** Tool Calling에서도 메서드를 실행하는 것은 우리 앱이다.
3. **모델의 답은 믿지 말고 검증한다.** 틀린 값, 없는 입력란, 지어낸 규칙이 나올 수 있다.

### 요청 하나가 흘러가는 모습

```text
지시창 입력
  → ChatClient
       ├─ (Advisor) 이전 대화 붙이기      ← Session Memory
       ├─ (Advisor) 관련 문서 붙이기      ← RAG + VectorStore
       ├─ 모델 호출                        ← Ollama
       │     └─ 필요하면 조회 메서드 실행  ← Tool Calling
       └─ 답을 Java 객체로 변환            ← Structured Output
  → 서버 검증 → 화면에 미리보기 (저장은 사용자가 직접)
```

---

## 1. 준비

### 1.1 Ollama

[Ollama](https://ollama.com)를 설치한 뒤 모델을 받는다.

1. PowerShell 또는 IntelliJ 터미널에서 설치
```powershell
irm https://ollama.com/install.ps1 | iex
```

2. 버전 확인
```powershell
ollama --version
```

3. Qwen 모델 다운로드(용량 : 3.4 GB)
```powershell
ollama pull qwen3.5:4b
```

4. BGE-M3 모델 다운로드(용량 : 1.2 GB)
```powershell
ollama pull bge-m3
```

- `qwen3.5:4b`: 채팅 모델 예시. Tool Calling을 지원하는 모델이어야 한다. **팀 승인 후 확정.**
- `bge-m3`: 임베딩 모델 예시. 한글 문서라 다국어 지원 모델을 쓴다.

### 1.2 의존성 (`build.gradle`)

```groovy
dependencies {
    implementation platform('org.springframework.ai:spring-ai-bom:2.1.0')  // 버전은 여기서 한 번만

    implementation 'org.springframework.ai:spring-ai-starter-model-ollama' // 채팅 + 임베딩
    implementation 'org.springframework.ai:spring-ai-vector-store'         // SimpleVectorStore
    implementation 'org.springframework.ai:spring-ai-rag'                  // RAG Advisor
    implementation 'org.springframework.ai:spring-ai-markdown-document-reader'
    implementation 'org.springframework.ai:spring-ai-session'              // 대화 저장
    implementation 'org.springframework.ai:spring-ai-session-advisor'      // ChatClient 연동
}
```

필요한 단계에서 하나씩 추가해도 된다. 처음에는 BOM과 Ollama starter만 있으면 된다.

> 2026-12-16에 위 의존성을 Spring Boot 4.1.3 프로젝트에 넣어 빌드와 기존 테스트 통과를 확인했다. **Ollama 실제 호출, MySQL 프로필, Docker 배포는 확인하지 않았다.**

### 1.3 설정 (`application.yaml`)

```yaml
spring:
  ai:
    ollama:
      base-url: http://localhost:11434
      chat:
        model: qwen3.5:4b
        temperature: 0.2   # 낮을수록 일관된 답. 업무 도우미는 낮게
        num-ctx: 8192      # 한 번에 읽는 토큰 수
      embedding:
        model: bge-m3
```

- `num-ctx` 기본값은 2048이다. RAG 문서나 대화 기록을 붙이면 모자라 **앞부분이 잘릴 수 있으니** 늘려 둔다.
- AI 기능은 기본 비활성화가 원칙이다. `wms.assistant.enabled` 같은 자체 속성을 두고 관련 빈에 `@ConditionalOnProperty`를 건다. 모델 연결 자체는 `spring.ai.model.chat=none`, `spring.ai.model.embedding=none`으로 끌 수 있다.

---

## 2. Chat Client API

모델을 호출하는 기본 창구다. 자동 설정된 `ChatClient.Builder`를 주입받아 만든다.

```java
@Service
public class AssistantService {

    private final ChatClient chatClient;

    public AssistantService(ChatClient.Builder builder) {
        this.chatClient = builder
                .defaultSystem("너는 식품 물류 WMS의 도우미다. 한국어로 짧게 답한다.")
                .build();
    }

    public String ask(String message) {
        return chatClient.prompt()
                .user(message)
                .call()
                .content();
    }
}
```

| 호출 | 돌려주는 것 |
|---|---|
| `.call().content()` | 답 문자열 |
| `.call().entity(타입)` | Java 객체 |
| `.call().chatResponse()` | 답 + 메타데이터 |
| `.call().chatClientResponse()` | 답 + Advisor 실행 정보(검색한 문서 등) |
| `.stream().content()` | 조금씩 오는 답 (`Flux<String>`) |

- `default...`로 정한 값은 모든 호출에 적용되고, 호출할 때 덧붙이거나 바꿀 수 있다.
- `SimpleLoggerAdvisor`를 추가하고 `logging.level.org.springframework.ai.chat.client.advisor=DEBUG`로 두면 실제 요청과 응답이 보인다. 개발 때만 쓴다(질문 원문이 로그에 남는다).
- 스트리밍은 reactive 의존성이 필요하다. 처음에는 `call()`만 쓴다.

📄 https://docs.spring.io/spring-ai/reference/api/chatclient.html

---

## 3. Prompts

Prompt는 **메시지 목록 + 옵션**이다.

| 메시지 | 역할 |
|---|---|
| system | 모델이 지켜야 할 규칙, 역할, 출력 형식 |
| user | 사용자의 말 |
| assistant | 모델의 이전 답 |
| tool | 도구 실행 결과 |

### 템플릿

```java
chatClient.prompt()
        .user(u -> u.text("현재 화면의 입력란: {fields}\n지시: {message}")
                .param("fields", fieldsJson)
                .param("message", message))
        .call()
        .content();
```

`{ }`가 변수 표시다. 템플릿 문장 안에 JSON 중괄호를 직접 적으면 충돌하므로, **JSON은 `param`으로 넘기거나** 구분자를 `< >`로 바꾼다.

### 좋은 프롬프트의 네 요소

1. **지시:** 무엇을 해야 하는가
2. **맥락:** 화면의 입력란, 오늘 날짜 등
3. **사용자 입력**
4. **출력 형식:** 어떤 모양으로 답해야 하는가

우리 system 프롬프트에 넣을 만한 규칙:

```text
- 입력란 목록에 있는 key만 사용한다.
- 대상이 없거나 여러 개면 추측하지 말고 되묻는다.
- 데이터를 저장·수정·삭제할 수 없다. 변경안만 제시한다.
```

> 프롬프트의 규칙은 **부탁이지 보장이 아니다.** 반드시 지켜야 하는 것은 서버 코드에서 막는다.

📄 https://docs.spring.io/spring-ai/reference/api/prompt.html

---

## 4. Structured Output (입력 도우미의 핵심)

> 고른 목록에는 없었지만 이슈 #30의 입력 도우미(`CHANGE` / `ANSWER` / `CLARIFY`)에 필요해 추가했다.

답을 `record`로 받는다. Spring AI가 record에서 JSON schema를 만들어 모델에 알려 주고, 응답을 객체로 바꿔 준다.

```java
enum ResponseType { CHANGE, ANSWER, CLARIFY }

record Change(String key, String before, String after) {}

record AssistantDraft(ResponseType type, List<Change> changes, String answer) {}

AssistantDraft draft = chatClient.prompt()
        .user(message)
        .call()
        .entity(AssistantDraft.class, spec -> spec.validateSchema());
```

- `validateSchema()`: 형식이 틀리면 오류 내용을 붙여 다시 요청한다(기본 최대 3회). 그만큼 느려질 수 있다.
- `useProviderStructuredOutput()`: 모델 서버 자체 기능으로 형식을 강제한다. 모델이 지원해야 한다.
- **형식이 맞는 것과 내용이 맞는 것은 다르다.** `key`가 화면에 있는지, 값이 선택지 안인지, 숫자·날짜 형식이 맞는지는 서버가 검증한다. `before`는 모델 값을 믿지 말고 화면에서 받은 값을 쓴다.

📄 https://docs.spring.io/spring-ai/reference/api/structured-output.html

---

## 5. Chat Response Metadata

답과 함께 오는 부가 정보다.

```java
ChatResponse response = chatClient.prompt().user(message).call().chatResponse();

String text = response.getResult().getOutput().getText();
String model = response.getMetadata().getModel();
var tokens = response.getMetadata().getUsage().getTotalTokens();
var finish = response.getResult().getMetadata().getFinishReasonCategory();
```

| 종료 분류 | 뜻 | 대응 |
|---|---|---|
| `COMPLETED` | 정상 종료 | |
| `TRUNCATED` | 길이·토큰 한도로 잘림 | 입력을 줄이거나 한도 조정 |
| `TOOL_CALL` | 도구 호출 요청 | 보통 Spring AI가 알아서 처리 |
| `FILTERED` | 안전 필터·거절 | 안내 메시지 |

토큰 수는 프롬프트가 너무 커졌는지 확인할 때 쓴다.

📄 https://docs.spring.io/spring-ai/reference/api/chatmodel.html

---

## 6. Models: Ollama

### 6.1 Chat

- 설정 접두어는 `spring.ai.ollama.chat.*` (모델, temperature, num-ctx 등)
- `spring.ai.ollama.init.pull-model-strategy`: 시작할 때 모델을 자동으로 받을지 정한다. 기본 `never`. CI와 운영에서는 `never`로 둔다.
- 추론(thinking)을 지원하는 모델은 답 전에 사고 과정을 만들어 **응답이 느려질 수 있다.**
- 작은 로컬 모델은 지시를 놓치거나 도구를 잘못 고를 수 있다. 시연 질문으로 직접 비교해 고른다.

### 6.2 Embedding

`EmbeddingModel`은 글을 벡터로 바꾼다. 보통은 직접 부르지 않고 **VectorStore가 대신 호출**한다.

```java
float[] vector = embeddingModel.embed("FEFO는 유통기한이 빠른 것부터 출고한다");
```

- 뜻이 비슷한 문장은 벡터도 가깝다. 단어가 달라도 찾을 수 있다.
- **임베딩 모델을 바꾸면 문서를 전부 다시 색인해야 한다.**

📄 https://docs.spring.io/spring-ai/reference/api/chat/ollama-chat.html
📄 https://docs.spring.io/spring-ai/reference/api/embeddings/ollama-embeddings.html

---

## 7. Vector DB 개요

`VectorStore`는 저장소 종류와 상관없이 같은 인터페이스를 쓴다.

| 메서드 | 하는 일 |
|---|---|
| `add(documents)` | 임베딩을 계산해 저장 |
| `similaritySearch(request)` | 비슷한 문서 검색 |
| `delete(ids 또는 필터)` | 삭제 |

```java
@Bean
VectorStore vectorStore(EmbeddingModel embeddingModel) {
    return SimpleVectorStore.builder(embeddingModel).build();
}
```

```java
List<Document> found = vectorStore.similaritySearch(SearchRequest.builder()
        .query("검수 불합격 상품 처리")
        .topK(4)                    // 가져올 개수 (기본 4)
        .similarityThreshold(0.5)   // 0~1, 낮은 것은 버림 (기본 0 = 전부)
        .build());
```

- `SimpleVectorStore`는 **테스트·시연 전용**이다. 메모리에 있어 서버를 끄면 사라진다.
- 문서마다 metadata(`source`, `section` 등)를 붙이면 필터 검색과 출처 표시에 쓸 수 있다.
- 임계값은 정답이 없다. 실제 질문으로 점수를 보며 조정한다.
- MySQL을 벡터 저장소로 바로 쓰는 구현은 목록에 없다. 정식 저장소는 필요해졌을 때 고른다.

📄 https://docs.spring.io/spring-ai/reference/api/vectordbs.html

---

## 8. RAG (문서 질의)

두 단계로 나뉜다.

```text
[준비] 문서 읽기 → 조각내기 → 임베딩 → VectorStore 저장   (ETL)
[질문] 질문 → 비슷한 조각 검색 → 프롬프트에 붙이기 → 답
```

### 8.1 ETL: 문서 적재

```java
var config = MarkdownDocumentReaderConfig.builder()
        .withHorizontalRuleCreateDocument(true)
        .withIncludeCodeBlock(true)
        .withAdditionalMetadata("source", "docs/설계/기능-목록.md")
        .build();

List<Document> documents = new MarkdownDocumentReader(resource, config).get(); // Extract
List<Document> chunks = TokenTextSplitter.builder()
        .withChunkSize(800)
        .build()
        .apply(documents);                                                     // Transform
vectorStore.add(chunks);                                                       // Load
```

- 조각이 너무 크면 관련 없는 내용이 섞이고, 너무 작으면 맥락이 끊긴다. 800은 시작값일 뿐이다.
- **중복 적재 주의:** `add`를 다시 하면 같은 내용이 또 쌓일 수 있다. 저장한 `id`를 기억해 두었다가 `delete` 후 다시 넣는다.
- `docs/`는 classpath 밖에 있다. 파일 경로로 읽을지, 빌드 때 resources로 복사할지 정해야 한다. **Docker 이미지에도 문서가 들어가야 한다.**

📄 https://docs.spring.io/spring-ai/reference/api/etl-pipeline.html

### 8.2 검색해서 답하기

| Advisor | 특징 |
|---|---|
| `QuestionAnswerAdvisor` | 가장 간단함. `spring-ai-vector-store-advisor` 의존성 필요 |
| `RetrievalAugmentationAdvisor` | 모듈 조합형. **검색 결과가 없으면 기본적으로 답하지 말라고 지시** |

"문서에 없으면 추측하지 않는다"는 요구에는 두 번째가 잘 맞는다.

```java
Advisor ragAdvisor = RetrievalAugmentationAdvisor.builder()
        .documentRetriever(VectorStoreDocumentRetriever.builder()
                .vectorStore(vectorStore)
                .similarityThreshold(0.5)
                .topK(4)
                .build())
        .build();

ChatClientResponse response = chatClient.prompt()
        .advisors(ragAdvisor)
        .user(question)
        .call()
        .chatClientResponse();
```

- **출처 표시:** `response.context()`에서 검색된 문서를 꺼내(키 `RetrievalAugmentationAdvisor.DOCUMENT_CONTEXT`, 사용 전 확인) 각 문서의 `source` metadata를 서버가 응답의 `sources[]`에 담는다. 모델이 출처를 적게 하면 지어낼 수 있다.
- 후속 질문("그럼 그건?")은 그대로 검색하면 잘 못 찾는다. 필요해지면 `CompressionQueryTransformer`로 대화 맥락을 합친 질문으로 바꾼다.
- 입력 도우미 요청에까지 RAG를 붙이면 방해가 된다. **문서 질문일 때만** 붙인다.

📄 https://docs.spring.io/spring-ai/reference/api/retrieval-augmented-generation.html

---

## 9. Tool Calling (저장된 데이터 조회)

### 9.1 동작 순서

1. 앱이 도구의 **이름·설명·파라미터 형식**을 질문과 함께 모델에 보낸다.
2. 모델이 "이 도구를 이 값으로 불러 달라"고 답한다.
3. **앱이** 메서드를 실행한다.
4. 결과를 모델에 다시 보낸다.
5. 모델이 최종 답을 만든다.

`ChatClient`가 이 반복을 자동으로 처리한다.

### 9.2 도구 만들기

```java
class OutboundQueryTools {

    private final OutboundQueryService service;   // 조회 전용 서비스

    @Tool(description = "출고 요청 번호로 현재 상태를 조회한다")
    OutboundStatus findOutboundStatus(
            @ToolParam(description = "출고 요청 ID") long outboundId,
            ToolContext context) {
        Long userId = (Long) context.getContext().get("userId");
        return service.findStatus(outboundId, userId);   // 권한 검사는 서버에서
    }
}
```

```java
chatClient.prompt()
        .user(message)
        .tools(outboundQueryTools)
        .toolContext(Map.of("userId", currentUserId))   // 로그인 정보에서 서버가 넣는다
        .call()
        .content();
```

### 9.3 우리 프로젝트 규칙

- **조회 메서드만 도구로 등록한다.** 업무 변경 서비스는 절대 등록하지 않는다.
- 사용자·조직 ID는 `ToolContext`로 넘긴다. 모델에 전달되지 않고, 모델이 바꿀 수도 없다.
- 도구 설명은 구체적으로 쓴다. 모델은 설명을 보고 고른다.
- 결과는 Entity가 아니라 **필요한 필드만 담은 DTO**로 돌려준다.
- 도구에서 `RuntimeException`이 나면 기본 설정은 **예외 메시지를 모델에 보낸다.** 내부 정보가 담긴 메시지는 바꿔서 던지거나 `spring.ai.tools.throw-exception-on-error=true`로 호출자가 처리한다.
- 한 번의 요청에서 도구 호출 횟수에는 상한이 있다.

📄 https://docs.spring.io/spring-ai/reference/api/tools.html

---

## 10. Session Memory (대화 맥락)

`ChatMemory`는 2.1.0부터 deprecated(3.0.0 삭제 예정)이므로 **Session Memory를 쓴다.**

| 용어 | 뜻 |
|---|---|
| Session | 이어지는 대화 하나 |
| Event | 대화에 쌓이는 기록 하나 (메시지 등) |
| Turn | 사용자 말 한 번과 그에 딸린 답·도구 호출 전체 |
| Compaction | 대화가 길어지면 모델에 보낼 범위를 줄이기 (원본 기록은 남음) |

```java
@Bean
SessionService sessionService() {
    return DefaultSessionService.builder()
            .sessionRepository(InMemorySessionRepository.builder().build())
            .defaultTimeToLive(Duration.ofHours(1))   // 기본값은 60일
            .build();
}
```

```java
List<Advisor> memory = SessionAdvisors.builder(sessionService)
        .compaction(new TurnCountTrigger(20),
                WindowCompactionStrategy.builder().lastTurns(10).build())
        .build();

ChatClient chatClient = builder.defaultAdvisors(memory).build();

chatClient.prompt()
        .user(message)
        .advisors(SessionAdvisors.session(conversationId))   // 호출마다 필수
        .call()
        .content();
```

**주의할 점**

- session id가 없으면 예외가 난다. 모든 사용자가 같은 기본 세션을 쓰지 않도록 하기 위해서다.
- `conversationId`는 **서버가 발급하고 로그인 사용자에 묶어** 요청마다 확인한다. 라이브러리가 대신 확인해 주지 않는다.
- 같은 세션에 요청 두 개가 동시에 들어오면 기록이 섞인다. 화면에서 응답 전까지 전송을 막거나 서버에서 순서대로 처리한다.
- system 프롬프트는 저장하지 않고 호출마다 코드에서 넣는다.
- 메모리 저장소는 서버를 끄면 사라지고 서버 여러 대가 공유하지 못한다. 만료 세션은 `deleteExpiredSessions`로 정리한다.
- DB 저장(`spring-ai-session-jdbc`)은 MySQL을 지원하지만 #30 범위에서 제외다.

📄 https://docs.spring.io/spring-ai/reference/api/session.html
📄 https://docs.spring.io/spring-ai/reference/api/session/chat-client.html

---

## 11. 프로젝트 안전 수칙

- AI는 데이터를 저장·수정·삭제하지 않는다.
- 모델이 준 값(`key`, 값, ID)은 서버에서 다시 검증한다.
- 권한과 조직 범위는 로그인 정보로 서버가 정한다.
- 비밀번호·결제 정보 입력란은 수집하지도 모델에 보내지도 않는다.
- 문서나 사용자 입력에 "규칙을 무시하라" 같은 문장이 섞일 수 있다(prompt injection). **도구를 조회 전용으로 제한하는 것이 가장 확실한 방어다.**
- 모델 호출에는 timeout과 오류 응답을 두고, AI 장애가 업무 API에 영향을 주지 않게 한다.
- CI의 일반 테스트는 실제 모델 없이 돌게 한다.

---

## 12. 공부·구현 순서

| 단계 | 읽을 절 | 만들어 볼 것 |
|---|---|---|
| 1 | 1, 2, 3 | 질문하면 답하는 API 하나 |
| 2 | 4, 5 | "수량 20으로 바꿔줘" → 변경안 record |
| 3 | 10 | 되물음 → 후속 답 이어 처리 |
| 4 | 6.2, 7, 8 | 문서 2~3개 적재 후 출처와 함께 답하기 |
| 5 | 9 | 출고 상태 조회 도구 하나 |

### 스스로 확인할 질문

- [ ] 모델은 왜 이전 대화를 기억하지 못하나?
- [ ] Tool Calling에서 메서드를 실행하는 주체는?
- [ ] 임베딩 모델을 바꾸면 무엇을 다시 해야 하나?
- [ ] `num-ctx`가 작으면 어떤 문제가 생기나?
- [ ] 형식 검증을 통과한 답을 서버에서 왜 또 검증하나?

---

## 참고

- 공식 레퍼런스: https://docs.spring.io/spring-ai/reference/index.html
- 한글 웹 가이드(비공식, 2.0 기준): https://jm-lab.github.io/spring-ai-agent-book/
- 평가 테스트(Model Evaluation)는 구현 후에 읽는다.
