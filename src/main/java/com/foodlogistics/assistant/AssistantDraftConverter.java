package com.foodlogistics.assistant;

import org.springframework.ai.converter.BeanOutputConverter;

import java.util.regex.Pattern;

// 4B 모델은 같은 키를 한 번 더 빈 값으로 써서 앞의 답을 지울 때가 있다. 그 빈 값을 버리고 읽는다
final class AssistantDraftConverter extends BeanOutputConverter<AssistantDraft> {

    private static final Pattern BLANK_AFTER_COMMA =
            Pattern.compile(",\\s*\"(?:type|answer)\"\\s*:\\s*(?:null|\"\")(?=\\s*[,}])");

    AssistantDraftConverter() {
        super(AssistantDraft.class);
    }

    @Override
    public AssistantDraft convert(String text) {
        return super.convert(BLANK_AFTER_COMMA.matcher(text).replaceAll(""));
    }
}
