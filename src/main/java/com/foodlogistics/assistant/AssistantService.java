package com.foodlogistics.assistant;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.List;

@Slf4j
@Service
@ConditionalOnProperty(name = "wms.assistant.enabled", havingValue = "true")
public class AssistantService {

    private final ChatClient chatClient;
    public AssistantService(ChatClient.Builder builder){
        this.chatClient = builder.build();
    }

    public AssistantRes.MessageDto ask(AssistantReq.MessageDto req) {
        String answer = chatClient.prompt()
                .user(req.message())
                .call()
                .content();
        return new AssistantRes.MessageDto(req.conversationId(), AssistantResponseType.ANSWER,
                List.of(), answer, List.of(), null);
    }


    // ===== B. 입력 도우미 + 화면 값 알려 주기 =====
    // TODO 4. system 프롬프트 작성
    //  - 입력란 목록에 있는 key만 사용
    //  - 값 변경 요청 -> CHANGE / 화면 값 질문 -> ANSWER / 대상이 없거나 여러 개 -> CLARIFY
    //  - 입출력 예시를 1개 이상 포함 (작은 모델은 예시가 있어야 형식을 잘 지킴)
    // TODO 5. fields(key, label, type, value, options)를 JSON으로 만들어 param으로 전달
    //         (템플릿 문자열에 JSON 중괄호를 직접 넣으면 충돌)
    // TODO 6. .content() 대신 .entity(AssistantDraft.class, ...)로 응답 받기
    // TODO 7. AssistantChangeValidator로 검증한 뒤 AssistantRes.MessageDto로 변환

    // ===== C. 실패 처리 =====
    // TODO 8. 모델 연결 실패·timeout·응답 변환 실패를 잡아 ApiException으로 변환
    //  - 필요하면 ErrorCode에 AI용 코드 추가 (예: 503)
    //  - 예외 원문이나 내부 주소를 응답에 그대로 내보내지 않는다

    // ===== D. 대화 맥락 (B, C가 끝난 뒤) =====
    // TODO 9.  conversationId가 없으면 서버에서 발급하고 userId에 묶기
    // TODO 10. conversationId가 있으면 소유자가 현재 userId인지 확인
    // TODO 11. 호출할 때 SessionAdvisors.session(conversationId) 연결
}
