package com.foodlogistics.assistant;

public enum AssistantResponseType {
    CHANGE, // 입력란 변경안
    ANSWER, // 답변
    CLARIFY // 대상이 없거나 여러 개인 경우 되묻기
}
