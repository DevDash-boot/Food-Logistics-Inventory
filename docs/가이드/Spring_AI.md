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
dependencyManagement {
    imports {
        mavenBom 'org.springframework.ai:spring-ai-bom:2.1.0'
    }
}

dependencies {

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

### 설정이 다른 ChatClient 여러 개

같은 모델을 쓰면서 system 프롬프트나 옵션만 다르게 하고 싶으면 `ChatClient` 빈을 여러 개 만든다.

```java
@Configuration
class ChatClientConfig {

    @Bean
    @Primary
    ChatClient defaultChatClient(ChatClient.Builder builder) {
        return builder.build();
    }

    @Bean
    ChatClient inputChatClient(ChatClient.Builder builder) {
        return builder.defaultSystem("너는 화면 입력 도우미다.").build();
    }
}
```

- 같은 타입의 빈이 둘 이상이면 Spring이 무엇을 주입할지 정하지 못한다. 기본으로 쓸 빈에 `@Primary`를 붙이거나, 주입받는 쪽에서 `@Qualifier("inputChatClient")`로 고른다.
- `ChatModel` 빈이 여러 개일 때(모델 제공자를 둘 이상 쓸 때)도 같은 이유로 하나에 `@Primary`가 필요할 수 있다.

### 스트리밍 응답을 객체로 받기

`stream()`에는 `entity()`가 없다. 조각을 모두 모은 뒤 `BeanOutputConverter`로 직접 변환한다.

```java
var converter = new BeanOutputConverter<>(new ParameterizedTypeReference<List<ProductSummary>>() {});

Flux<String> flux = chatClient.prompt()
        .user(u -> u.text("""
                        상품 목록을 요약해 줘.
                        {format}
                        """)
                .param("format", converter.getFormat()))   // 원하는 JSON 형식을 프롬프트에 넣는다
        .stream()
        .content();

String content = flux.collectList().block().stream().collect(Collectors.joining());
List<ProductSummary> result = converter.convert(content);
```

### 이미지 함께 보내기 (Multimodality)

user 메시지에는 글과 함께 이미지 같은 미디어를 붙일 수 있다.

```java
String answer = chatClient.prompt()
        .user(u -> u.text("이 사진에 보이는 포장 상태를 설명해 줘")
                .media(MimeTypeUtils.IMAGE_PNG, new ClassPathResource("/sample.png")))
        .call()
        .content();
```

- **모델이 지원해야 한다.** Ollama에서는 LLaVA 같은 비전 모델이 필요하다.
- 미디어는 user 메시지에만 의미가 있고, 모델의 답은 텍스트다.
- #30 범위에는 없다. 검수 사진 판독 같은 기능을 생각할 때 참고한다.

📄 https://docs.spring.io/spring-ai/reference/api/chatclient.html
📄 https://docs.spring.io/spring-ai/reference/api/multimodality.html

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

### 상황별로 고르기

| 상황 | 쓰는 것 |
|---|---|
| 기본 (모든 제공업체에서 동작) | `.entity(Type.class)` |
| `List<T>`, `Map<K,V>` 같은 제네릭 타입 | `.entity(new ParameterizedTypeReference<List<Change>>() {})` |
| 형식이 틀리면 자동 재시도 | `.entity(Type.class, spec -> spec.validateSchema())` |
| 요청 단계에서 형식 강제 | `.entity(Type.class, spec -> spec.useProviderStructuredOutput())` |
| 강제 + 재시도 둘 다 | `.entity(Type.class, spec -> spec.useProviderStructuredOutput().validateSchema())` |
| 객체와 토큰 사용량 등 메타데이터를 같이 | `.responseEntity(...)` (오버로드는 `entity`와 동일) |
| 모델이 JSON을 마크다운 펜스나 다른 형식으로 감쌈 | `StructuredOutputConverter<T>`를 구현해 `.entity(converter)`에 전달 |
| 스트리밍 | 지원하지 않음. 2절 "스트리밍 응답을 객체로 받기" 참고 |

### 입력란을 system 프롬프트로 알려 주는 예

```java
this.chatClient = builder
        .defaultSystem("""
                너는 화면 입력 도우미다. 화면에는 입력란이 두 개 있다.
                1. key: quantity / 이름: 수량 / 현재 값: 10
                2. key: memo / 이름: 메모 / 현재 값: 없음

                규칙
                - 위 입력란의 값을 바꿔 달라면 type=CHANGE. key에는 quantity 또는 memo, after에는 새 값만 쓴다.
                - 위에 없는 입력란을 바꿔 달라면 type=CLARIFY, changes는 비우고 answer에 되묻는 말을 쓴다.
                - 그 밖의 질문이면 type=ANSWER, changes는 비우고 answer에 답을 쓴다.

                예시
                - 입력: 메모를 파손주의로 해줘
                - 출력: type=CHANGE, key=memo, after=파손주의
                """)
        .build();
```

규칙만 적는 것보다 **입출력 예시를 하나라도 같이 주면** 작은 모델이 형식을 더 잘 따른다.

### 안전 필터에 걸렸을 때

차단되거나 거절된 응답은 보통 비어 있거나, 잘려 있거나, 거절 문구다. 요청한 객체로 바꿀 수 없으면 `ContentFilteredException`이 난다.

```java
try {
    AssistantDraft draft = chatClient.prompt()
            .user(message)
            .call()
            .entity(AssistantDraft.class);
} catch (ContentFilteredException ex) {
    String reason = ex.getFinishReason();  // 제공업체가 쓰는 이름. 예: "content_filter"
    String text = ex.getText();            // 제공업체가 돌려준 내용. 비어 있을 수 있음
}
```

- JSON 파싱에 실패한 경우 그 파싱 오류가 예외의 원인(cause)으로 들어 있다.
- 필터 표시가 있는 응답이라도 **객체로 변환에 성공하면 그대로 반환된다.** 예외가 없다고 정상 답이라는 보장은 없다.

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
| `OTHER` | 제공업체 공통 의미가 없거나 Spring AI가 모르는 이유 | 원문 이유를 로그로 확인 |
| `UNSPECIFIED` | 제공업체가 이유를 주지 않음 | |

- 분류는 제공업체마다 다른 종료 이유를 같은 값으로 맞춰 준 것이다. 제공업체가 쓴 원문 이름은 `getFinishReason()`으로 본다.
- **Ollama는 모델이 도구를 요청할 때도 일반 종료(stop)로 보고한다.** 도구 호출 여부를 `TOOL_CALL`만으로 판단하지 않는다.

토큰 수는 프롬프트가 너무 커졌는지 확인할 때 쓴다.

📄 https://docs.spring.io/spring-ai/reference/api/chatmodel.html

### 지표와 추적 (Observability)

Actuator와 Micrometer를 쓰면 Spring AI 호출이 자동으로 측정된다.

| 관측 이름 | 대상 |
|---|---|
| `spring.ai.chat.client` | ChatClient 호출 |
| `spring.ai.advisor` | Advisor 하나하나 |
| `gen_ai.client.operation` | ChatModel, EmbeddingModel 등 모델 호출 |
| `gen_ai.client.token.usage` | 입력·출력·전체 토큰 수 |
| `spring.ai.tool` | 도구 실행 |
| `db.vector.client.operation` | VectorStore 저장·삭제·검색 |

프롬프트와 답의 내용은 기본적으로 남기지 않는다. 아래 속성은 모두 기본값이 `false`다.

```yaml
spring:
  ai:
    chat:
      client:
        observations:
          log-prompt: false
          log-completion: false
      observations:
        log-prompt: false
        log-completion: false
    tools:
      observations:
        include-content: false   # 도구 인수와 결과
```

켜면 사용자 질문과 업무 데이터가 로그·추적에 남는다. 운영에서는 끄고 둔다.

📄 https://docs.spring.io/spring-ai/reference/observability/index.html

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

## 7. Advisors

Advisor는 모델 호출 앞뒤에 끼어들어 요청이나 응답을 읽고 바꾸는 구성 요소다. Session Memory, RAG, Tool Calling이 모두 Advisor로 동작한다.

| 인터페이스 | 용도 |
|---|---|
| `CallAdvisor` | `call()`에 적용. `adviseCall(request, chain)` 구현 |
| `StreamAdvisor` | `stream()`에 적용. `adviseStream(request, chain)` 구현 |
| `BaseAdvisor` | `before` / `after`만 구현하는 간단한 형태 |

### 기본 제공 Advisor

| Advisor | 하는 일 |
|---|---|
| `SessionMemoryAdvisor`, `SessionTurnAdvisor` | 대화 맥락 (`SessionAdvisors`로 함께 만든다) |
| `QuestionAnswerAdvisor` | 단순 RAG |
| `RetrievalAugmentationAdvisor` | 모듈형 RAG |
| `ToolCallingAdvisor` | 도구 호출 반복. `ChatClient`가 기본으로 자동 등록 |
| `SafeGuardAdvisor` | 부적절한 요청을 모델에 보내기 전에 거절 |
| `ReReadingAdvisor` | 질문을 한 번 더 읽게 해 추론을 돕는 기법(RE2) |
| `SimpleLoggerAdvisor` | 요청·응답 로그 |

### 실행 순서

- `getOrder()` 값이 **작을수록 요청 때 먼저, 응답 때 나중에** 실행된다(스택 구조).
- 값이 같으면 순서가 보장되지 않는다.

### 직접 만들기

```java
public class TimingAdvisor implements CallAdvisor {

    @Override
    public String getName() {
        return getClass().getSimpleName();
    }

    @Override
    public int getOrder() {
        return 0;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        long start = System.nanoTime();
        ChatClientResponse response = chain.nextCall(request);   // 다음 Advisor 또는 모델 호출
        System.out.println("ms=" + (System.nanoTime() - start) / 1_000_000);
        return response;
    }
}
```

```java
ChatClient chatClient = builder.defaultAdvisors(new TimingAdvisor()).build();
```

📄 https://docs.spring.io/spring-ai/reference/api/advisors.html

---

## 8. Vector DB 개요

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

## 9. RAG (문서 질의)

두 단계로 나뉜다.

```text
[준비] 문서 읽기 → 조각내기 → 임베딩 → VectorStore 저장   (ETL)
[질문] 질문 → 비슷한 조각 검색 → 프롬프트에 붙이기 → 답
```

### 9.1 ETL: 문서 적재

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

### 9.2 검색해서 답하기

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

### 9.3 QuestionAnswerAdvisor 조정

**임계값과 개수**

```java
var qaAdvisor = QuestionAnswerAdvisor.builder(vectorStore)
        .searchRequest(SearchRequest.builder().similarityThreshold(0.8d).topK(6).build())
        .build();
```

**요청마다 검색 범위 바꾸기** — SQL과 비슷한 필터 표현식을 Advisor 파라미터로 넘긴다.

```java
String content = chatClient.prompt()
        .user(question)
        .advisors(a -> a.param(QuestionAnswerAdvisor.FILTER_EXPRESSION, "type == '출고'"))
        .call()
        .content();
```

**프롬프트 템플릿 바꾸기** — 템플릿에는 `query`(질문)와 `question_answer_context`(검색 결과) 자리가 있어야 한다.

```java
PromptTemplate template = PromptTemplate.builder()
        .renderer(StTemplateRenderer.builder().startDelimiterToken('<').endDelimiterToken('>').build())
        .template("""
                <query>

                참고 문서는 아래와 같다.
                ---------------------
                <question_answer_context>
                ---------------------

                규칙
                1. 참고 문서에 답이 없으면 모른다고 답한다.
                2. "문서에 따르면" 같은 말은 쓰지 않는다.
                """)
        .build();

var qaAdvisor = QuestionAnswerAdvisor.builder(vectorStore)
        .promptTemplate(template)
        .build();
```

### 9.4 RetrievalAugmentationAdvisor 구성 요소

단계별 부품을 끼워 넣는 구조다.

```text
질문
 → ① 쿼리 변환 (Query Transformer)
 → ② 쿼리 확장 (Query Expander)
 → ③ 검색 (Document Retriever)
 → ④ 결합 (Document Joiner)
 → ⑤ 후처리 (Document Post-Processor)
 → ⑥ 프롬프트에 붙이기 (Query Augmenter)
 → 모델
```

검색기만 넣으면 **Naive RAG**, 변환기 등을 더하면 **Advanced RAG**다.

```java
Advisor advisor = RetrievalAugmentationAdvisor.builder()
        .queryTransformers(RewriteQueryTransformer.builder()
                .chatClientBuilder(chatClientBuilder.build().mutate())
                .build())
        .documentRetriever(VectorStoreDocumentRetriever.builder()
                .vectorStore(vectorStore)
                .similarityThreshold(0.50)
                .build())
        .build();
```

#### ① 쿼리 변환

| 변환기 | 하는 일 | 쓸 만한 때 |
|---|---|---|
| `CompressionQueryTransformer` | 대화 기록 + 후속 질문을 독립된 질문 하나로 압축 | 대화가 길고 "그럼 두 번째는?" 같은 질문 |
| `RewriteQueryTransformer` | 질문을 검색에 맞게 다시 씀 | 질문이 장황하거나 모호함, 관계없는 말이 섞임 |
| `TranslationQueryTransformer` | 임베딩 모델이 지원하는 언어로 번역. 이미 그 언어거나 언어를 모르면 그대로 둠 | 임베딩 모델 언어와 질문 언어가 다름 |

```java
Query query = Query.builder()
        .text("그럼 냉동은?")
        .history(new UserMessage("냉장 상품 입고 온도 기준이 뭐야?"),
                new AssistantMessage("0도 이상 10도 이하입니다."))
        .build();

Query transformed = CompressionQueryTransformer.builder()
        .chatClientBuilder(chatClientBuilder)
        .build()
        .transform(query);
```

```java
QueryTransformer translator = TranslationQueryTransformer.builder()
        .chatClientBuilder(chatClientBuilder)
        .targetLanguage("korean")
        .build();
```

변환기는 모두 모델을 한 번 더 부른다. 그만큼 느려진다.

#### ② 쿼리 확장

`MultiQueryExpander`는 질문을 뜻이 조금씩 다른 여러 문장으로 늘려 검색 적중 확률을 높인다. 원래 질문도 기본으로 포함되며 `includeOriginal(false)`로 뺀다.

```java
List<Query> queries = MultiQueryExpander.builder()
        .chatClientBuilder(chatClientBuilder)
        .numberOfQueries(3)
        .includeOriginal(false)
        .build()
        .expand(new Query("반품된 상품은 언제 다시 출고할 수 있어?"));
```

#### ③ 검색

`VectorStoreDocumentRetriever`는 임계값, `topK`, metadata 필터를 지원한다. 필터는 고정값으로도, `Supplier`로 호출 시점에도 정할 수 있다.

```java
DocumentRetriever retriever = VectorStoreDocumentRetriever.builder()
        .vectorStore(vectorStore)
        .similarityThreshold(0.73)
        .topK(5)
        .filterExpression(() -> new FilterExpressionBuilder()
                .eq("organizationId", currentOrganizationId())   // 호출 시점에 평가
                .build())
        .build();
```

요청별 필터도 줄 수 있고, **검색기 필터와 요청 필터가 둘 다 있으면 요청 필터가 이긴다.** 조직 범위처럼 반드시 지켜야 하는 조건에 사용자 입력으로 만든 요청 필터를 섞지 않는다.

```java
Query query = Query.builder()
        .text("출고 확정 조건")
        .context(Map.of(VectorStoreDocumentRetriever.FILTER_EXPRESSION, "type == '출고'"))
        .build();
List<Document> documents = retriever.retrieve(query);
```

#### ④ 결합

`ConcatenationDocumentJoiner`는 여러 쿼리·여러 출처에서 찾은 문서를 하나로 합친다. 중복 문서는 처음 나온 것만 남고 점수는 그대로 둔다.

```java
List<Document> documents = new ConcatenationDocumentJoiner().join(documentsForQuery);
```

#### ⑤ 후처리

모델에 보내기 전에 순위를 다시 매기거나, 관계없는·중복된 문서를 빼거나, 내용을 압축한다. 2.1.0에는 의사결정 모델(decision model)로 판단하는 두 구현이 있다. 둘 다 **문서마다 모델을 호출**하므로 비용과 시간이 든다.

**`DecisionDocumentReranker`** — 문서마다 "이 구절이 질문에 답이 되는가?"를 물어 순서를 다시 정한다. 벡터 검색은 주제가 비슷한 후보를 찾는 데 좋지만, 비슷하다고 답이 들어 있는 것은 아니기 때문이다.

```java
DocumentPostProcessor reranker = DecisionDocumentReranker.builder(decisionModel)
        .topK(5)
        .build();
```

| 옵션 | 기본값 | 뜻 |
|---|---|---|
| `question` | 답이 되는지 묻는 질문 | 관련성 판단 질문을 도메인에 맞게 교체 |
| `options` | 모델 기본값 | 모든 호출에 함께 보낼 모델 옵션 |
| `topK` | 전부 유지 | 재정렬 후 남길 문서 수 |
| `minimumScore` | `0.0` | 이 점수 미만은 제외. 0이면 순서만 바뀜 |
| `timeout` | 60초 | 전체 심사를 기다리는 최대 시간 |
| `concurrency` | `4` | 동시에 심사하는 문서 수 |
| `virtualThreads` | `false` | 가상 스레드 사용 (JDK 21 이상) |
| `executor` | `concurrency` 크기 스레드 풀 | 직접 만든 실행기 사용. 이때 동시 실행 제한은 적용되지 않음 |

- 점수는 metadata의 `DecisionDocumentReranker.SCORE_METADATA_KEY`에 남는다.
- 호출 실패·시간 초과·판단 거부된 문서는 삭제하지 않고 **점수 없이 맨 뒤에** 둔다. "0점"과 "점수 없음"은 다르다.

**`DecisionDocumentFilter`** — 문서마다 네 가지를 묻고 프롬프트에 넣을지 정한다. 위에서부터 먼저 맞는 규칙이 적용된다.

| 순서 | 질문 | 기본 조건 | 결과 |
|---|---|---|---|
| 1 | `contains_prompt_injection` — 읽는 시스템에 지시를 내리려 하는가 | 0.70 이상 | 제외 |
| 2 | `contradicts_query_premise` — 질문의 전제와 충돌하는가 | 0.70 이상 | **유지** (`CONFLICTING`) |
| 3 | `is_relevant` — 이 주제를 다루는가 | 0.45 미만 | 제외 |
| 4 | `contains_answer_evidence` — 답의 근거가 있는가 | 0.55 이상 | 유지 (`INCLUDED`) |
| 5 | 그 밖 | | 제외 |

```java
DocumentPostProcessor filter = DecisionDocumentFilter.builder(decisionModel)
        .policy(new DecisionDocumentFilter.Policy(0.70, 0.70, 0.45, 0.55))
        .concurrency(8)
        .build();
```

- 전제와 충돌하는 문서를 남기는 이유는 질문의 잘못된 가정을 바로잡는 근거가 되기 때문이다. 분류는 metadata의 `DecisionDocumentFilter.CLASSIFICATION_METADATA_KEY`로 구분한다.
- `timeout`(60초), `concurrency`(4), `virtualThreads`, `executor`, `options`는 reranker와 같다.
- **기본 설정은 fail-open이다.** 모델 호출이 실패하면 문서가 검사 없이 통과하고 경고 로그만 남는다(`Could not screen ... passing them through unscreened`). 검사가 꼭 필요하면 `failClosed(true)`로 두어 검사하지 못한 문서를 버린다.
- `classify(DecisionResponse)`를 쓰면 모델 없이 정책 분기를 단위 테스트할 수 있다.

둘을 같이 쓸 때는 **필터 먼저, 재정렬 나중**이다. 버릴 문서의 순위를 매길 필요가 없다.

```java
Advisor advisor = RetrievalAugmentationAdvisor.builder()
        .documentRetriever(retriever)
        .documentPostProcessors(
                DecisionDocumentFilter.builder(decisionModel).build(),
                DecisionDocumentReranker.builder(decisionModel).topK(5).build())
        .build();
```

#### ⑥ 검색 결과가 없을 때

기본은 빈 컨텍스트를 허용하지 않아, 찾은 문서가 없으면 모델에 답하지 말라고 지시한다. 문서 없이도 답하게 하려면 켠다.

```java
.queryAugmenter(ContextualQueryAugmenter.builder()
        .allowEmptyContext(true)
        .build())
```

### 9.5 답이 근거에 맞는지 평가하기 (Model Evaluation)

`Evaluator`는 모델의 답을 다른 모델 호출로 채점한다.

| 구현 | 확인하는 것 |
|---|---|
| `RelevancyEvaluator` | 답이 질문과 검색된 문서에 맞는가 |
| `FactCheckingEvaluator` | 답의 주장이 문서로 뒷받침되는가 (지어낸 답 잡기) |

```java
ChatResponse chatResponse = chatClient.prompt(question)
        .advisors(ragAdvisor)
        .call()
        .chatResponse();

EvaluationRequest request = new EvaluationRequest(
        question,
        chatResponse.getMetadata().get(RetrievalAugmentationAdvisor.DOCUMENT_CONTEXT),
        chatResponse.getResult().getOutput().getText());

RelevancyEvaluator evaluator = new RelevancyEvaluator(ChatClient.builder(chatModel));
assertThat(evaluator.evaluate(request).isPass()).isTrue();
```

실제 모델이 필요하고 결과가 흔들릴 수 있으므로 CI의 일반 테스트와 분리한다.

📄 https://docs.spring.io/spring-ai/reference/api/retrieval-augmented-generation.html
📄 https://docs.spring.io/spring-ai/reference/api/testing.html

---

## 10. Tool Calling (저장된 데이터 조회)

### 10.1 동작 순서

1. 앱이 도구의 **이름·설명·파라미터 형식**을 질문과 함께 모델에 보낸다.
2. 모델이 "이 도구를 이 값으로 불러 달라"고 답한다.
3. **앱이** 메서드를 실행한다.
4. 결과를 모델에 다시 보낸다.
5. 모델이 최종 답을 만든다.

`ChatClient`가 이 반복을 자동으로 처리한다.

### 10.2 도구 만들기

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

#### `@Tool` 속성

| 속성 | 뜻 |
|---|---|
| `name` | 도구 이름. 기본값은 메서드 이름. 모델에 주는 도구들 안에서 고유해야 한다 |
| `description` | 무엇을 하고 언제 쓰는지. 없으면 모델이 언제 부를지 모른다 |
| `returnDirect` | 결과를 모델에 다시 보내지 않고 호출자에게 바로 반환 |
| `requiresConfirmation` | 실행 전에 반복을 멈춰 사용자가 승인하거나 거부하게 함 |
| `resultConverter` | 반환값을 문자열로 바꾸는 방법을 `ToolCallResultConverter`로 교체 |

파라미터는 `@ToolParam(description = "...")`으로 설명하고, `@ToolParam(required = false)` 또는 `@Nullable`로 선택 항목으로 만든다.

#### 애너테이션 없이 만들기

소스를 고칠 수 없는 클래스거나 실행 중에 도구를 만들어야 하면 `MethodToolCallback`을 쓴다. `toolObject`는 인스턴스 메서드에 필수, static 메서드에는 선택이다.

```java
Method method = ReflectionUtils.findMethod(StockTools.class, "findStock", String.class);

MethodToolCallback callback = MethodToolCallback.builder()
        .toolDefinition(ToolDefinitions.builder(method)
                .description("SKU로 가용 재고를 조회한다")
                .build())
        .toolMethod(method)
        .toolObject(new StockTools())
        .build();
```

람다, 메서드 참조, `Function`·`Supplier`·`Consumer`는 `FunctionToolCallback`을 쓴다. 빈으로 등록해 두면 필요한 곳에 주입해 쓸 수 있다.

```java
@Configuration(proxyBeanMethods = false)
class StockToolsConfig {

    @Bean
    ToolCallback currentStock(StockQueryService service) {
        return FunctionToolCallback.builder("currentStock", service::findStock)
                .description("SKU로 가용 재고를 조회한다")
                .inputType(StockRequest.class)
                .build();
    }
}
```

#### 도구를 전달하는 범위

```java
// 이번 호출에만
chatClient.prompt()
        .user(message)
        .tools(outboundQueryTools, currentStock)
        .call();

// 이 client의 모든 호출에
ChatClient client = ChatClient.builder(chatModel)
        .defaultTools(outboundQueryTools, currentStock)
        .build();
```

### 10.3 우리 프로젝트 규칙

- **조회 메서드만 도구로 등록한다.** 업무 변경 서비스는 절대 등록하지 않는다.
- 사용자·조직 ID는 `ToolContext`로 넘긴다. 모델에 전달되지 않고, 모델이 바꿀 수도 없다.
- 도구 설명은 구체적으로 쓴다. 모델은 설명을 보고 고른다.
- 결과는 Entity가 아니라 **필요한 필드만 담은 DTO**로 돌려준다.
- 도구에서 `RuntimeException`이 나면 기본 설정은 **예외 메시지를 모델에 보낸다.** 내부 정보가 담긴 메시지는 바꿔서 던지거나 `spring.ai.tools.throw-exception-on-error=true`로 호출자가 처리한다.
- 한 번의 요청에서 도구 호출 횟수에는 상한이 있다.

### 10.4 도구 호출 인수 스트리밍

인수를 스트리밍하는 모델(Anthropic, OpenAI, Amazon Bedrock Converse, DeepSeek)은 모델이 인수를 쓰는 동안 UI에 진행 상황을 보여 줄 수 있다.

```java
chatClient.prompt(message)
        .tools(tools)
        .stream()
        .chatResponse()
        .subscribe(response -> response.getResults().forEach(generation -> {
            for (MessagePart part : generation.getOutput().getParts()) {
                if (part instanceof ToolCallPart toolCallPart && StreamingParts.isPartial(part)) {
                    ToolCall delta = toolCallPart.toolCall();
                    ui.showToolCallProgress(delta.id(), delta.name(), delta.arguments());
                }
            }
        }));
```

부분 조각은 아직 도구 호출이 아니다. 도구를 실행하지 않고 대화 기록에도 저장되지 않는다. 완성된 도구 호출이 뒤에 따로 오고, 그때 `ToolCallingAdvisor`가 실행한다.

### 10.5 도구 인수 증강

도구의 입력 schema에 필드를 덧붙여, 모델이 도구를 부를 때 추가 정보(예: 이 도구를 고른 이유)를 함께 내게 하는 기능이다.

| 구성 요소 | 역할 |
|---|---|
| `AugmentedToolCallbackProvider<T>` | 도구 객체나 provider를 감싸 모든 도구에 record `T`의 필드를 추가 |
| `AugmentedToolCallback<T>` | `ToolCallback` 하나를 감쌈 |
| `AugmentedArgumentEvent<T>` | 소비자에게 전달되는 이벤트. `toolDefinition()`, `rawInput()`, `arguments()` |
| `ToolInputSchemaAugmenter` | schema를 직접 다루는 저수준 유틸리티 |

### 10.6 MCP 도구

MCP(Model Context Protocol)는 AI 앱이 외부 서버의 도구·리소스·프롬프트를 쓰는 표준 방식이다. Spring AI는 양방향을 지원한다. **#30 범위에는 없고 의존성도 추가하지 않았다.**

**다른 MCP 서버의 도구 쓰기**

```groovy
implementation 'org.springframework.ai:spring-ai-starter-mcp-client'
```

설정한 서버에 자동으로 연결해 도구를 찾고 동기 또는 비동기 클라이언트로 제공한다. `spring.ai.mcp.client.toolcallback.enabled=false`로 끌 수 있다.

```java
@Autowired
SyncMcpToolCallbackProvider mcpTools;

chatClient.prompt()
        .user(message)
        .tools(new LocalTools(), mcpTools)   // 로컬 @Tool과 MCP 도구를 섞어 쓸 수 있다
        .call()
        .content();
```

**우리 메서드를 MCP 도구로 내보내기**

```groovy
implementation 'org.springframework.ai:spring-ai-starter-mcp-server-webmvc'
```

```java
@Component
public class StockMcpTools {

    @McpTool(description = "SKU로 가용 재고를 조회한다")
    public int findStock(@McpToolParam(description = "상품 SKU") String sku) {
        return stockQueryService.findAvailable(sku);
    }
}
```

📄 https://docs.spring.io/spring-ai/reference/api/tools.html

---

## 11. Session Memory (대화 맥락)

`ChatMemory`는 2.1.0부터 deprecated(3.0.0 삭제 예정)이므로 **Session Memory를 쓴다.**

| 용어 | 뜻 |
|---|---|
| Session | 이어지는 대화 하나 |
| Event | 대화에 쌓이는 기록 하나 (메시지 등) |
| Turn | 사용자 말 한 번과 그에 딸린 답·도구 호출 전체 |
| Compaction | 대화가 길어지면 모델에 보낼 범위를 줄이기 (원본 기록은 남음) |

### 모듈 구성

| 모듈 | 들어 있는 것 |
|---|---|
| `spring-ai-session` | `Session`, `SessionEvent`, `SessionService`, `SessionRepository`, 압축 기능, `InMemorySessionRepository`. `ChatClient`에 의존하지 않음 |
| `spring-ai-session-advisor` | `ChatClient` 연동: `SessionMemoryAdvisor`, `SessionTurnAdvisor`, `SessionAdvisors` |
| `spring-ai-session-jdbc` | `JdbcSessionRepository`. PostgreSQL, MySQL, MariaDB, SQL Server, H2용 schema 스크립트 포함 |
| `spring-ai-autoconfigure-model-session`, `spring-ai-autoconfigure-model-session-jdbc` | `SessionService`, `JdbcSessionRepository` 빈과 속성 자동 구성 |
| `spring-ai-starter-model-session-jdbc` | 위를 묶은 JDBC starter. DB에 저장하려면 이것 하나를 추가 |

### 사용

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

## 12. 프로젝트 안전 수칙

- AI는 데이터를 저장·수정·삭제하지 않는다.
- 모델이 준 값(`key`, 값, ID)은 서버에서 다시 검증한다.
- 권한과 조직 범위는 로그인 정보로 서버가 정한다.
- 비밀번호·결제 정보 입력란은 수집하지도 모델에 보내지도 않는다.
- 문서나 사용자 입력에 "규칙을 무시하라" 같은 문장이 섞일 수 있다(prompt injection). **도구를 조회 전용으로 제한하는 것이 가장 확실한 방어다.**
- 모델 호출에는 timeout과 오류 응답을 두고, AI 장애가 업무 API에 영향을 주지 않게 한다.
- CI의 일반 테스트는 실제 모델 없이 돌게 한다.

---

## 13. 공부·구현 순서

| 단계 | 읽을 절 | 만들어 볼 것 |
|---|---|---|
| 1 | 1, 2, 3 | 질문하면 답하는 API 하나 |
| 2 | 4, 5 | "수량 20으로 바꿔줘" → 변경안 record |
| 3 | 7, 11 | 되물음 → 후속 답 이어 처리 |
| 4 | 6.2, 8, 9 | 문서 2~3개 적재 후 출처와 함께 답하기 |
| 5 | 10 | 출고 상태 조회 도구 하나 |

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
- 평가 테스트(Model Evaluation, 9.5)는 구현 후에 읽는다.
