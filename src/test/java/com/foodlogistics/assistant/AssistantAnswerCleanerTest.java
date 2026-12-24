package com.foodlogistics.assistant;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AssistantAnswerCleanerTest {

    @Test
    void 지시문을_옮긴_문장만_지운다() {
        assertThat(AssistantAnswerCleaner.clean("규칙에 따라 절차를 묻는 말에는 도구를 부르지 않고 참고 문서로 답합니다. "
                + "현재 화면의 입력란이 없으므로 제목을 변경할 수 없습니다."))
                .isEqualTo("현재 화면의 입력란이 없으므로 제목을 변경할 수 없습니다.");
    }

    @Test
    void 지시문만_있으면_안내_문구로_바꾼다() {
        assertThat(AssistantAnswerCleaner.clean("type은 ANSWER입니다.")).isEqualTo("지금 화면에서는 처리할 수 없습니다.");
    }

    @Test
    void 일반_답은_그대로_둔다() {
        String answer = "출고 현황입니다.\n- 긴급 대기: 0건";
        assertThat(AssistantAnswerCleaner.clean(answer)).isEqualTo(answer);
        assertThat(AssistantAnswerCleaner.clean(null)).isNull();
    }
}
