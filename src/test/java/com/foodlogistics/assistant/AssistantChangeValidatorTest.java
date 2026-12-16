package com.foodlogistics.assistant;

// TODO [파일 순서 8/9] 이전: AssistantChangeValidator
//      통과하면 -> AssistantService로 돌아가 B, C 단계

// [기능] 변경안 검증 규칙 단위 테스트. Spring, Ollama 없이 돌아야 한다. (CI에서 실행됨)
class AssistantChangeValidatorTest {

    // TODO 정상: 화면에 있는 key + 올바른 값 -> CHANGE, before는 요청의 value
    // TODO 실패: 화면에 없는 key -> 제외
    // TODO 실패: 선택지에 없는 값 -> 제외
    // TODO 실패: number 칸에 "스무개", date 칸에 "2026-13-40" -> 제외
    // TODO 실패: 비밀번호·결제 정보 입력란 -> 제외
    // TODO 경계: 일부만 유효 -> 유효한 것만 남고 warning 있음
    // TODO 경계: 전부 무효 -> CLARIFY
}
