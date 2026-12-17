package com.foodlogistics.assistant;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.InMemorySessionRepository;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.ai.session.compaction.TurnCountTrigger;
import org.springframework.ai.session.compaction.WindowCompactionStrategy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
@ConditionalOnProperty(name = "wms.assistant.enabled", havingValue = "true")
public class AssistantService {

    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;
    private final AssistantChangeValidator validator;
    private final Map<String, Long> owners = new ConcurrentHashMap<>();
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
            - 출력: type=CHANGE, fieldId=quantity, after=20
            """;

    // 준비: 대화 기억 기능을 붙인 ChatClient를 만든다
    public AssistantService(ChatClient.Builder builder, ObjectMapper objectMapper, AssistantChangeValidator validator) {
        // 대화를 적어 둘 공책 (메모리에 저장, 1시간 뒤 만료)
        SessionService sessionService = DefaultSessionService.builder()
                .sessionRepository(InMemorySessionRepository.builder().build())
                .defaultTimeToLive(Duration.ofHours(1))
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
    public AssistantRes.MessageDto ask(Long userId, AssistantReq.MessageDto req) {
        // 1. 대화 ID를 정한다 (없으면 발급, 있으면 본인 것인지 확인)
        String conversationId = resolveConversationId(userId, req.conversationId());
        // 2. 화면의 입력란 목록을 AI가 읽을 수 있게 JSON 문자열로 바꾼다
        String fieldsJson = objectMapper.writeValueAsString(req.fields());
        // 3. AI를 호출해 답을 객체로 받는다 (실패하면 503)
        AssistantDraft draft;
        try {
            draft = chatClient.prompt()
                    .system(SYSTEM_PROMPT)
                    .user(u -> u.text("""
                                    현재 화면의 입력란: {fields}
                                    사용자 지시: {message}
                                    """)
                            .param("fields", fieldsJson)
                            .param("message", req.message()))
                    .advisors(SessionAdvisors.session(conversationId))
                    .call()
                    .entity(AssistantDraft.class);
        } catch (Exception e) {
            log.error("AI 호출 실패", e);
            throw new ApiException(ErrorCode.AI_UNAVAILABLE);
        }
        // 4. AI의 답을 그대로 믿지 않고 검증한 뒤 반환한다
        return validator.validate(conversationId, draft, req.fields());
    }

    // 대화 ID 관리: 새 대화면 발급하고, 남의 대화 ID면 403으로 막는다
    private String resolveConversationId(Long userId, String conversationId) {
        if (conversationId != null) {
            if (!userId.equals(owners.get(conversationId))) {
                throw new ApiException(ErrorCode.FORBIDDEN);
            }
            return conversationId;
        }
        String newId = UUID.randomUUID().toString();
        owners.put(newId, userId);
        return newId;
    }
}
