package com.foodlogistics.assistant;

// TODO [파일 순서 9/9] 이전: AssistantService B, C 단계
//      통과하면 -> AssistantService로 돌아가 D 단계

// [기능] API 테스트. 실제 Ollama를 부르지 않고 ChatModel 또는 AssistantService를 mock으로 대체한다.
class AssistantControllerTest {

    // TODO 로그인하지 않고 호출 -> 401
    // TODO message가 비어 있음 -> 400
    // TODO 정상 호출 -> 200, 응답 필드가 API 문서와 일치
    // TODO 모델 오류·timeout -> 정해 둔 오류 응답, 내부 정보 노출 없음
    // TODO wms.assistant.enabled=false -> API가 열리지 않음
    // TODO AI 요청 전후로 DB 데이터와 재고 수량이 바뀌지 않음
    // TODO 다른 사용자의 conversationId로 호출 -> 거절 (D 단계)
}
