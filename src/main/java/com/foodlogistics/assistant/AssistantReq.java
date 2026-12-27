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
        TEXT, NUMBER, DATE, SELECT, DATETIME
    }

    // 지시창 요청(AI에게 입력하는 칸)
    @Schema(name = "AssistantMessageDto")
    public record MessageDto(
            // 사용자가 지시창에 입력한 내용
            @NotBlank(message = "입력 내용은 필수입니다.")
            @Size(max = 1000, message = "1000자 이하로 입력해주세요.") String message,
            @Size(max = 100, message = "대화 ID는 100자 이하입니다.")
            String conversationId, // 대화 ID (이어지는 대화를 구분)
            // 요청을 보낸 화면의 ID
            @NotBlank(message = "화면 ID는 필수입니다.")
            @Size(max = 100, message = "화면 ID는 100자 이하입니다.") String screenId,
            // 현재 화면의 입력란 목록
            @NotNull(message = "입력란 목록은 필수입니다.")
            @Size(max = 50, message = "입력란은 50개 이하입니다.")
            List<@Valid @NotNull FieldDto> fields) {
    }

    // 현재 화면의 입력란 하나(AI가 고쳐줄 내용)
    @Schema(name = "AssistantFieldDto")
    public record FieldDto(
            // 입력란을 구분하는 ID
            @NotBlank(message = "입력란 ID는 필수입니다.")
            @Size(max = 100, message = "입력란 ID는 100자 이하입니다.") String fieldId,
            // 화면에 보이는 입력란 이름
            @NotBlank(message = "입력란 이름은 필수입니다.")
            @Size(max = 200, message = "입력란 이름은 200자 이하입니다.") String label,
            // 입력란 종류 (문자, 숫자, 날짜, 선택)
            @NotNull(message = "입력란 종류는 필수입니다.") FieldType type,
            // 입력란의 현재값
            @Size(max = 10000, message = "입력란의 값은 10000자 이하입니다.") String value,
            // 고를 수 있는 선택지 목록
            @Size(max = 500, message = "선택지는 500개 이하입니다.")
            List<@NotNull @Size(max = 200, message = "선택지는 200자 이하입니다.") String> options) {
    }
}
