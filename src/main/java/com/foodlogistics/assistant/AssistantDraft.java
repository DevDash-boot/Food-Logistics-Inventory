package com.foodlogistics.assistant;

import java.util.List;

public record AssistantDraft(
        AssistantResponseType type, List<Change> changes, String answer) {

    public record Change(String fieldId, String after) {
    }
}
