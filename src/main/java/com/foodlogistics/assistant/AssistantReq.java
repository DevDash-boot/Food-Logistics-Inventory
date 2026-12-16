package com.foodlogistics.assistant;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public class AssistantReq {

    private AssistantReq() {
    }

    // 입력란의 종류
    public enum FieldType {
        TEXT, NUMBER, DATE, SELECT
    }

    // 지시창 요청
    @Schema(name = "AssistantMessageDto")
    public record MessageDto(
            @NotBlank(message = "입력 내용은 필수입니다.")
            @Size(max = 1000, message = "1000자 이하로 입력해주세요.") String message,
            String conversationId,
            @NotBlank(message = "화면 ID는 필수입니다.") String screenId,
            @NotNull(message = "입력란 목록은 필수입니다.")
            @Size(max = 50, message = "입력란은 50개 이하입니다.")
            List<@Valid @NotNull FieldDto> fields) {
    }

    // 현재 화면의 입력란 하나
    @Schema(name = "AssistantFieldDto")
    public record FieldDto(
            @NotBlank(message = "입력란 key는 필수입니다.") String key,
            @NotBlank(message = "입력란 이름은 필수입니다.") String label,
            @NotNull(message = "입력란 종류는 필수입니다.") FieldType type,
            String value,
            List<String> options) {
    }
}
