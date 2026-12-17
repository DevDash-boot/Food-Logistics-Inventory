package com.foodlogistics.assistant;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;

import java.util.List;

public class AssistantRes {

    private AssistantRes() {
    }

    // 지시창 요청에 대한 AI 도우미의 응답 전체
    @Getter
    @Schema(name = "AssistantMessageRes")
    public static class MessageDto {
        private String conversationId; // 대화 ID
        private AssistantResponseType type; // 응답 종류
        private List<ChangeDto> changes; // 바꿀 값을 모아놓은 변경 목록
        private String answer; // 사용자에게 보여줄 답변
        private List<String> sources; // 답변의 근거 출처 목록
        private String warning; // 경고 문구 (제외된 변경의 이유 등)

        public MessageDto(String conversationId, AssistantResponseType type, List<ChangeDto> changes, String answer, List<String> sources, String warning) {
            this.conversationId = conversationId;
            this.type = type;
            this.changes = changes == null ? List.of() : changes;
            this.answer = answer;
            this.sources = sources == null ? List.of() : sources;
            this.warning = warning;
        }
    }

    // 입력란 하나를 어떤 값에서 어떤 값으로 바꿀지에 대한 제안
    @Getter
    @Schema(name = "AssistantChangeRes")
    public static class ChangeDto{
        private String fieldId; // 변경할 입력란의 ID
        private String before; // 변경 전 값(현재 값)
        private String after; // 변경 후 값(바뀔 값)

        public ChangeDto(String fieldId, String before, String after) {
            this.fieldId = fieldId;
            this.before = before;
            this.after = after;
        }
    }
}
