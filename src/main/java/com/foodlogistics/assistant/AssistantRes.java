package com.foodlogistics.assistant;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;

import java.util.List;

public class AssistantRes {

    private AssistantRes() {
    }

    @Getter
    @Schema(name = "AssistantMessageRes")
    public static class MessageDto {
        private String conversationId;
        private AssistantResponseType type;
        private List<ChangeDto> changes;
        private String answer;
        private List<String> sources;
        private String warning;

        public MessageDto(String conversationId, AssistantResponseType type, List<ChangeDto> changes, String answer, List<String> sources, String warning) {
            this.conversationId = conversationId;
            this.type = type;
            this.changes = changes == null ? List.of() : changes;
            this.answer = answer;
            this.sources = sources == null ? List.of() : sources;
            this.warning = warning;
        }
    }

    @Getter
    @Schema(name = "AssistantChangeRes")
    public static class ChangeDto{
        private String key;
        private String before;
        private String after;

        public ChangeDto(String key, String before, String after) {
            this.key = key;
            this.before = before;
            this.after = after;
        }
    }
}
