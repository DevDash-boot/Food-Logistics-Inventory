package com.foodlogistics.assistant;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.document.Document;
import org.springframework.ai.session.*;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.ai.session.compaction.TurnCountTrigger;
import org.springframework.ai.session.compaction.WindowCompactionStrategy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@Slf4j
@Service
@ConditionalOnProperty(name = "wms.assistant.enabled", havingValue = "true")
public class AssistantService {

    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;
    private final AssistantChangeValidator validator;
    private final SessionRepository sessionRepository;
    private final SessionService sessionService;

    private static final Duration SESSION_TTL = Duration.ofHours(1);
    // 대화 주인의 사용자 ID를 세션에 적어 두는 이름
    private static final String OWNER_KEY = "assistant.userId";
    // 되물은 동안 넣으려던 값을 기억해 두는 이름
    private static final String PENDING_VALUE_KEY = "assistant.pending.value";

    // 지시문: 모든 요청에서 AI에게 먼저 알려 주는 역할과 규칙
    private static final String SYSTEM_PROMPT = """
            너는 식품 물류 WMS 화면의 입력 도우미다.
            
            규칙
            - 값을 바꿔 달라는 요청이면 type은 CHANGE
            - 화면에 있는 값을 물어보는 질문이면 type은 ANSWER
            - 대상 입력란이 없거나 여러 개여서 정할 수 없으면 추측하지 말고 type은 CLARIFY
            - 입력란 목록에 있는 fieldId만 사용한다.
            
            예시
            - 입력: 수량 20으로 바꿔줘
            - 출력: {"type": "CHANGE", "changes": [{"fieldId": "quantity", "after": "20"}]}
            - 입력: 지금 수량이 몇이야?
            - 출력: {"type": "ANSWER", "changes": [], "answer": "현재 수량은 10입니다."}
            - ANSWER와 CLARIFY는 answer를 반드시 채우고, 같은 키를 두 번 쓰지 않는다
            """;

    private final AssistantDocSearch assistantDocSearch;
    private final AssistantOutboundTools assistantOutboundTools;
    private final Clock clock;

    // 준비: 대화 기억 기능을 붙인 ChatClient를 만든다
    public AssistantService(ChatClient.Builder builder, ObjectMapper objectMapper, AssistantChangeValidator validator, AssistantDocSearch assistantDocSearch, AssistantOutboundTools assistantOutboundTools, SessionRepository sessionRepository, Clock clock) {
        this.clock = clock;
        this.sessionRepository = sessionRepository;
        this.assistantDocSearch = assistantDocSearch;
        this.assistantOutboundTools = assistantOutboundTools;
        // 대화를 적어 둘 공책 (DB에 저장, 1시간 뒤 만료)
        this.sessionService = DefaultSessionService.builder()
                .sessionRepository(sessionRepository)
                .defaultTimeToLive(SESSION_TTL)
                .build();

        // 호출할 때 공책을 읽고 쓰는 담당. 대화가 길어지면 최근 3번만 남긴다
        List<Advisor> memory = SessionAdvisors.builder(sessionService)
                .compaction(new TurnCountTrigger(6), WindowCompactionStrategy.builder().lastTurns(3).build())
                .build();

        this.chatClient = builder.defaultAdvisors(memory).build();
        this.objectMapper = objectMapper;
        this.validator = validator;
    }

    // 지시 처리: AI에게 물어보고, 답을 검증해서 돌려준다
    public AssistantRes.MessageDto ask(Long userId, Long organizationId, AssistantReq.MessageDto req) {
        // 1. 대화 ID를 정한다 (없으면 발급, 있으면 본인 것인지 확인)
        String conversationId = resolveConversationId(userId, req.conversationId());
        // 2. 직전에 "어느 입력란인가요?"라고 되물었고 이번 답으로 정해지면, 모델을 부르지 않고 바로 변경안을 만든다
        AssistantRes.MessageDto resolved = resolvePending(conversationId, req);
        if (resolved != null) {
            return resolved;
        }
        // 3. 서버가 바로 답할 수 있는 말이면 모델을 부르지 않는다
        Map<String, Object> toolContext = createToolContext(organizationId);
        AssistantRes.MessageDto direct = answerWithoutModel(conversationId, req.message(), new ToolContext(toolContext));
        if (direct != null) {
            return direct;
        }
        // 4. 참고 문서를 찾아 AI를 호출한다 (실패하면 503)
        List<Document> documents = searchDocuments(req.message());
        AtomicInteger toolCalls = new AtomicInteger();
        toolContext.put(AssistantOutboundTools.CALL_COUNT, toolCalls);
        AssistantDraft draft = askModel(conversationId, req, documents, toolContext, toolCalls);
        // 5. 출고 요청을 물었는데 모델이 조회 도구를 부르지 않았으면, 모델의 말 대신 서버가 조회해서 답한다
        Long askedOrderId = AssistantLookupFallback.orderIdAskedFor(req.message());
        if (askedOrderId != null && toolCalls.get() == 0 && draft.type() != AssistantResponseType.CHANGE) {
            log.info("모델이 조회 도구를 부르지 않아 서버가 출고 요청 {}번을 조회한다", askedOrderId);
            String answer = AssistantLookupFallback.describe(
                    assistantOutboundTools.getOutboundOrder(askedOrderId, new ToolContext(toolContext)));
            // 다음 지시("그 수량으로 바꿔줘")에서 모델이 알 수 있게 대화에 남긴다
            sessionService.appendMessage(conversationId, new AssistantMessage(answer));
            return textReply(conversationId, AssistantResponseType.ANSWER, answer);
        }
        // 6. AI의 답을 그대로 믿지 않고 검증한 뒤 반환한다
        return verify(conversationId, draft, req, documents, toolCalls.get());
    }

    // 조회 도구에 넘길 조직과 권한. 피킹 현황은 업무 API와 같은 역할만 조회한다
    private Map<String, Object> createToolContext(Long organizationId) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean canViewPicking = authentication != null && authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(a -> a.equals("ROLE_OUTBOUND_STAFF") || a.equals("ROLE_ORG_ADMIN"));
        Map<String, Object> context = new HashMap<>();
        if (organizationId != null) {
            context.put("organizationId", organizationId);
        }
        context.put(AssistantOutboundTools.CAN_VIEW_PICKING, canViewPicking);
        return context;
    }

    // 조회만 하는 말, 삭제해 달라는 말, 값 없이 고쳐 달라는 말은 서버가 답한다. 해당하지 않으면 null
    private AssistantRes.MessageDto answerWithoutModel(String conversationId, String message, ToolContext context) {
        Long orderId = AssistantLookupFallback.plainLookupOrderId(message);
        if (orderId != null) {
            return rememberedReply(conversationId, message, AssistantResponseType.ANSWER,
                    AssistantLookupFallback.describe(assistantOutboundTools.getOutboundOrder(orderId, context)));
        }
        if (AssistantLookupFallback.isDeleteRequest(message)) {
            return rememberedReply(conversationId, message, AssistantResponseType.ANSWER,
                    "저는 삭제를 하지 않습니다. 출고 요청 화면에서 직접 처리해 주세요.");
        }
        if (AssistantLookupFallback.isEditWithoutValue(message)) {
            return rememberedReply(conversationId, message, AssistantResponseType.CLARIFY,
                    "무엇을 어떤 값으로 바꿀까요? 예: 수량 20으로 바꿔줘");
        }
        LookupKind kind = AssistantLookupFallback.plainStatusQuestion(message);
        if (kind != null) {
            Object result = switch (kind) {
                case SUMMARY -> assistantOutboundTools.getOutboundSummary(context);
                case STALLED -> assistantOutboundTools.getStalledPickingTasks(context);
                case SHORT_REASONS -> assistantOutboundTools.getShortReasons(context);
                case EXPIRING -> assistantOutboundTools.getExpiringInventory(context);
            };
            return rememberedReply(conversationId, message, AssistantResponseType.ANSWER,
                    AssistantLookupFallback.describeStatus(kind, result));
        }
        String lotNumber = AssistantLookupFallback.plainLotNumber(message);
        if (lotNumber != null) {
            return rememberedReply(conversationId, message, AssistantResponseType.ANSWER,
                    AssistantLookupFallback.describeLot(assistantOutboundTools.getLotStock(lotNumber, context)));
        }
        return null;
    }

    // 모델을 거치지 않은 답을 대화에 남기고 돌려준다
    private AssistantRes.MessageDto rememberedReply(String conversationId, String message,
                                                    AssistantResponseType type, String answer) {
        remember(conversationId, message, answer);
        return textReply(conversationId, type, answer);
    }

    private List<Document> searchDocuments(String message) {
        try {
            return assistantDocSearch.search(message);
        } catch (Exception e) {
            log.error("문서 검색 실패", e);
            throw new ApiException(ErrorCode.AI_UNAVAILABLE);
        }
    }

    // AI를 호출해 답을 객체로 받는다. 형식이 깨진 답이면 대화를 되돌리고 한 번만 다시 부른다
    private AssistantDraft askModel(String conversationId, AssistantReq.MessageDto req, List<Document> documents,
                                    Map<String, Object> toolContext, AtomicInteger toolCalls) {
        // 화면의 입력란 목록을 AI가 읽을 수 있게 JSON 문자열로 바꾼다
        String fieldsJson = objectMapper.writeValueAsString(req.fields());
        String systemExtra = "\n- 오늘은 " + LocalDate.now(clock)
                + "이다. DATE 입력란의 after는 yyyy-MM-dd, DATETIME 입력란의 after는 yyyy-MM-ddTHH:mm 형식으로 쓴다."
                + " 시각을 말하지 않으면 09:00으로 한다.\n"
                + toSystemExtra(documents);
        // 재시도 때 되돌릴 대화 기록
        List<SessionEvent> history = sessionService.getEvents(conversationId);
        try {
            return callModel(systemExtra, fieldsJson, req.message(), toolContext, conversationId, true);
        } catch (Exception e) {
            if (!isRetryable(e)) {
                log.error("AI 호출 실패", e);
                throw new ApiException(ErrorCode.AI_UNAVAILABLE);
            }
            log.warn("AI 호출 실패, 한 번 더 시도", e);
            // 첫 시도의 도구 호출 수 제거
            toolCalls.set(0);
            restoreHistory(conversationId, history);
            try {
                return callModel(systemExtra, fieldsJson, req.message(), toolContext, conversationId, !calledTypeAsTool(e));
            } catch (Exception retryFailure) {
                log.error("AI 재호출 실패", retryFailure);
                throw new ApiException(ErrorCode.AI_UNAVAILABLE,
                        "답을 만들지 못했습니다. 조회와 변경을 두 문장으로 나눠 다시 말해 주세요.");
            }
        }
    }

    // 없는 입력란이나 모호한 지시를 걸러 내고, 되물을 때는 넣으려던 값을 적어 둔다
    private AssistantRes.MessageDto verify(String conversationId, AssistantDraft draft, AssistantReq.MessageDto req,
                                           List<Document> documents, int toolCalls) {
        boolean fromDocuments = AssistantSourcePolicy.isFromDocuments(draft.answer(), req.fields(), toolCalls);
        List<String> sources = !fromDocuments ? List.of() : documents.stream()
                .map(document -> String.valueOf(document.getMetadata().get("source")))
                .distinct()
                .toList();
        AssistantRes.MessageDto res = validator.validate(conversationId, draft, req.fields(), sources);
        AssistantRes.MessageDto guarded = AssistantAmbiguityGuard.apply(res, req.message(), req.fields());
        if (guarded.getType() == AssistantResponseType.CLARIFY) {
            // 지시에 적힌 값 우선
            String requested = AssistantAmbiguityGuard.requestedValue(req.message());
            rememberPending(conversationId, requested != null ? List.of(requested)
                    : res.getChanges().stream().map(AssistantRes.ChangeDto::getAfter).distinct().toList());
        }
        // 입력란 없는 화면의 되묻기 문구 고정
        if (req.fields().isEmpty() && guarded.getType() == AssistantResponseType.CLARIFY
                && guarded.getAnswer() != null && guarded.getAnswer().contains("입력란")) {
            return textReply(conversationId, AssistantResponseType.CLARIFY, "이 화면에는 바꿀 입력란이 없습니다.");
        }
        return guarded;
    }

    // 변경안 없이 글만 있는 응답
    private static AssistantRes.MessageDto textReply(String conversationId, AssistantResponseType type, String answer) {
        return new AssistantRes.MessageDto(conversationId, type, List.of(), answer, List.of(), null);
    }

    // 되묻기 전에 모델이 넣으려던 값이 하나로 같으면, 다음 답을 위해 세션에 적어 둔다
    private void rememberPending(String conversationId, List<String> values) {
        Session session = sessionRepository.findById(conversationId);
        if (values.size() != 1 || session == null) {
            return;
        }
        Map<String, Object> metadata = new HashMap<>(session.metadata());
        metadata.put(PENDING_VALUE_KEY, values.get(0));
        saveMetadata(session, metadata);
    }

    // 적어 둔 값이 있으면 지우고, 이번 메시지가 입력란 하나를 가리킬 때 그 입력란의 변경안을 돌려준다
    private AssistantRes.MessageDto resolvePending(String conversationId, AssistantReq.MessageDto req) {
        Session session = sessionRepository.findById(conversationId);
        if (session == null || !session.metadata().containsKey(PENDING_VALUE_KEY)) {
            return null;
        }
        // "입고 말고"처럼 고르지 않은 답이면 적어 둔 값을 그대로 두고 다시 묻는다
        if (AssistantAmbiguityGuard.rejects(req.message(), req.fields())) {
            String question = "알겠습니다. 그럼 어느 입력란을 바꿀까요? 입력란 이름을 말해 주세요.";
            return rememberedReply(conversationId, req.message(), AssistantResponseType.CLARIFY, question);
        }
        Map<String, Object> metadata = new HashMap<>(session.metadata());
        String value = String.valueOf(metadata.remove(PENDING_VALUE_KEY));
        saveMetadata(session, metadata);

        AssistantReq.FieldDto field = AssistantAmbiguityGuard.pick(req.message(), req.fields());
        if (field == null) {
            return null;
        }
        AssistantDraft draft = new AssistantDraft(AssistantResponseType.CHANGE,
                List.of(new AssistantDraft.Change(field.fieldId(), value)), null);
        remember(conversationId, req.message(), "%s에 %s 변경안을 제안했습니다.".formatted(field.label(), value));
        return validator.validate(conversationId, draft, req.fields());
    }

    // 모델을 거치지 않고 답한 대화는 advisor가 적어 주지 않으므로 직접 적는다
    private void remember(String conversationId, String message, String answer) {
        sessionService.appendMessage(conversationId, new UserMessage(message));
        sessionService.appendMessage(conversationId, new AssistantMessage(answer));
    }

    // 세션의 다른 값은 그대로 두고 metadata만 바꿔 저장한다
    private void saveMetadata(Session session, Map<String, Object> metadata) {
        Session.Builder builder = Session.builder()
                .id(session.id())
                .createdAt(session.createdAt())
                .expiresAt(session.expiresAt());
        metadata.forEach(builder::metadata);
        sessionRepository.save(builder.build());
    }

    // 대화 ID 관리: 새 대화면 발급하고, 남의 대화 ID면 403으로 막는다
    private String resolveConversationId(Long userId, String conversationId) {
        if (conversationId != null) {
            Session session = sessionRepository.findById(conversationId);
            if (session == null
                    || (session.expiresAt() != null && session.expiresAt().isBefore(Instant.now()))
                    || !userId.toString().equals(String.valueOf(session.metadata().get(OWNER_KEY)))) {
                throw new ApiException(ErrorCode.FORBIDDEN);
            }
            return conversationId;
        }
        String newId = UUID.randomUUID().toString();
        sessionRepository.deleteExpiredSessions(Instant.now());
        sessionService.create(CreateSessionRequest.builder()
                .id(newId)
                .timeToLive(SESSION_TTL)
                .metadata(OWNER_KEY, userId.toString())
                .build());
        return newId;
    }

    // 검색된 문서 조각과 추가 규칙을 system 프롬프트에 붙일 문자열로 만든다
    private String toSystemExtra(List<Document> documents) {
        String tools = """
                
                - 사용할 수 있는 도구는 getOutboundOrder, getOutboundSummary, getStalledPickingTasks, getShortReasons, getExpiringInventory, getLotStock 여섯 개다. 이름을 바꾸거나 만들지 않는다
                - getOutboundOrder의 인자는 {"orderId": 번호}, getLotStock의 인자는 {"lotNumber": "LOT 번호"}, 나머지 네 도구는 인자가 없다
                - 오늘 출고, 긴급 대기, 상태별 건수를 물으면 getOutboundSummary
                - 오래 걸리는 작업, 방치된 작업을 물으면 getStalledPickingTasks
                - 부족이 왜 나는지 물으면 getShortReasons
                - 유통기한이 임박한 재고를 물으면 getExpiringInventory
                - LOT 번호를 말하며 재고나 남은 수량을 물으면 getLotStock
                - 처리 방법, 절차, 규칙을 묻는 말에는 도구를 부르지 않고 참고 문서로 답한다
                - 저장된 출고 요청의 상태를 물으면 getOutboundOrder로 확인하고 type은 ANSWER
                - 저장된 출고 요청의 값을 입력란에 넣어 달라면 먼저 getOutboundOrder로 값을 확인하고, type은 CHANGE, after에는 조회한 값을 넣는다
                - 조회하지 못했으면 값을 지어내지 말고 type은 ANSWER로 조회하지 못했다고 답한다
                """;
        if (documents.isEmpty()) {
            return tools;
        }
        String chunks = documents.stream()
                .map(document -> "[" + document.getMetadata().get("source") + "]\n" + document.getText())
                .collect(Collectors.joining("\n\n"));
        return tools + """
                - 규칙 질문은 type은 ANSWER, 아래 문서로만 답하고 문서에 없으면 모른다고 답한다.
                
                참고 문서
                """ + chunks;
    }

    private AssistantDraft callModel(String systemExtra, String fieldsJson, String message,
                                     Map<String, Object> toolContext, String conversationId, boolean withTools) {
        ChatClient.ChatClientRequestSpec request = chatClient.prompt()
                .system(SYSTEM_PROMPT + systemExtra)
                .user(u -> u.text("""
                                    현재 화면의 입력란: {fields}
                                    사용자 지시: {message}
                                    """)
                        .param("fields", fieldsJson)
                        .param("message", message))
                .advisors(SessionAdvisors.session(conversationId));
        if (withTools) {
            request = request.tools(assistantOutboundTools).toolContext(toolContext);
        }
        return request.call().entity(new AssistantDraftConverter());
    }

    // 응답 type 이름의 도구 호출 여부
    private boolean calledTypeAsTool(Exception e) {
        String message = String.valueOf(e.getMessage());
        return Arrays.stream(AssistantResponseType.values())
                .anyMatch(type -> message.endsWith("No ToolCallback found for tool name: " + type.name()));
    }

    // 실패한 시도가 남긴 메시지 제거
    private void restoreHistory(String conversationId, List<SessionEvent> history) {
        Session session = sessionRepository.findById(conversationId);
        if (session == null) {
            return;
        }
        sessionRepository.delete(conversationId);
        sessionRepository.save(session);
        history.forEach(sessionService::appendEvent);
    }

    // 다시 해볼지 판별
    private boolean isRetryable(Exception e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof JacksonException) {
                return true;
            }
            String message = cause.getMessage();
            if (message != null && message.contains("No ToolCallback found for tool name")) {
                return true;
            }
            // 모델이 만든 깨진 도구 호출
            if (message != null && message.contains("XML syntax error")) {
                return true;
            }
        }
        return false;
    }
}
