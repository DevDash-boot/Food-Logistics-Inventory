package com.foodlogistics.assistant;


public record AssistantDraft(
        // TODO 1. AssistantResponseType type
        // TODO 2. List<Change> changes
        // TODO 3. String answer
) {
    // TODO 4. 안쪽에 record Change(key, after) 정의
    //  - before는 받지 않는다. 현재값은 서버가 요청에서 채운다.
    //  - conversationId, sources, warning도 모델이 정할 값이 아니므로 넣지 않는다.
}
