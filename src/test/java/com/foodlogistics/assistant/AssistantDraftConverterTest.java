package com.foodlogistics.assistant;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AssistantDraftConverterTest {

    @Test
    void 뒤에_붙은_빈_중복_키가_앞의_값을_지우지_않는다() {
        AssistantDraft draft = new AssistantDraftConverter().convert(
                "{\"type\": \"ANSWER\", \"answer\": \"검수 중이어야 합니다.\", \"changes\": [], \"answer\": null, \"type\": \"\"}");

        assertThat(draft.type()).isEqualTo(AssistantResponseType.ANSWER);
        assertThat(draft.answer()).isEqualTo("검수 중이어야 합니다.");
    }
}
