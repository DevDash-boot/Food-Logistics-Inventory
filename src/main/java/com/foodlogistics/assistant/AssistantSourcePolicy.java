package com.foodlogistics.assistant;

import java.util.List;

// 문서를 보고 한 답이 아닌데 출처가 붙는 것을 막는다. 모델에게 묻지 않고 서버가 확실한 경우만 판단한다
final class AssistantSourcePolicy {

    private static final List<String> NO_ANSWER_PHRASES = List.of(
            "알 수 없", "알수 없", "알지 못", "모릅니다", "조회하지 못", "변경할 수 없", "입력란이 없",
            "저장되어 있지 않", "관리하지 않는");

    private AssistantSourcePolicy() {
    }

    static boolean isFromDocuments(String answer, List<AssistantReq.FieldDto> fields, int toolCalls) {
        if (toolCalls > 0 || answer == null) {
            return false;
        }
        if (NO_ANSWER_PHRASES.stream().anyMatch(answer::contains)) {
            return false;
        }
        // 화면의 입력란 이름과 현재 값을 그대로 말하면 화면 값을 알려 준 답이다
        return fields.stream().noneMatch(f -> f.value() != null && !f.value().isBlank()
                && answer.contains(f.label()) && answer.contains(f.value()));
    }
}
