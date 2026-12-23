package com.foodlogistics.assistant;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

// 모델이 답에 옮겨 적은 내부 지시문 제거
final class AssistantAnswerCleaner {

    private static final List<String> INSTRUCTION_PHRASES =
            List.of("도구를 부르지", "도구를 호출하지", "참고 문서로 답", "type은");
    private static final String EMPTY_ANSWER = "지금 화면에서는 처리할 수 없습니다.";

    private AssistantAnswerCleaner() {
    }

    static String clean(String answer) {
        if (answer == null || INSTRUCTION_PHRASES.stream().noneMatch(answer::contains)) {
            return answer;
        }
        String cleaned = answer.lines()
                .map(line -> Arrays.stream(line.split("(?<=[.!?])\\s+"))
                        .filter(sentence -> INSTRUCTION_PHRASES.stream().noneMatch(sentence::contains))
                        .collect(Collectors.joining(" ")))
                .collect(Collectors.joining("\n"))
                .strip();
        return cleaned.isEmpty() ? EMPTY_ANSWER : cleaned;
    }
}
