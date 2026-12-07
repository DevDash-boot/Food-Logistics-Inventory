package com.foodlogistics.common.response;

import com.foodlogistics.common.exception.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

public record ErrorResponse(String code, String message, OffsetDateTime timestamp, List<FieldErrorDetail> errors) {

    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    // 필드 단위 오류가 없는 실패 응답. errors는 생략하지 않고 빈 배열로 내려간다.
    public static ResponseEntity<ErrorResponse> fail(ErrorCode errorCode) {
        return fail(errorCode, List.of());
    }

    // 기본 문구 대신 직접 쓴 문구를 담는 실패 응답. code와 HTTP 상태는 ErrorCode를 따른다.
    public static ResponseEntity<ErrorResponse> fail(ErrorCode errorCode, String message) {
        return fail(errorCode, message, List.of());
    }

    // 필드 단위 오류(검증 실패 등)를 함께 담는 실패 응답
    public static ResponseEntity<ErrorResponse> fail(ErrorCode errorCode, List<FieldErrorDetail> errors) {
        return fail(errorCode, errorCode.getMessage(), errors);
    }

    // 실패 응답을 만드는 공통 메서드. code·HTTP 상태는 ErrorCode가 정하고,
    // message가 비어 있으면 ErrorCode 기본 문구를, errors가 null이면 빈 배열을 쓴다.
    private static ResponseEntity<ErrorResponse> fail(ErrorCode errorCode, String message, List<FieldErrorDetail> errors) {
        ErrorResponse body = new ErrorResponse(
                errorCode.name(),
                message == null || message.isBlank() ? errorCode.getMessage() : message,
                OffsetDateTime.now(ZONE),
                errors == null ? List.of() : errors);
        return ResponseEntity.status(errorCode.getStatus()).body(body);
    }

    // Spring의 FieldError와 이름이 겹치지 않도록 FieldErrorDetail로 둔다.
    public record FieldErrorDetail(String field, String reason) {
    }


    public static void errorWrite(HttpServletResponse res , ErrorCode errorCode , ObjectMapper objectMapper) throws IOException{
        ResponseEntity<ErrorResponse> errorResponse = fail(errorCode);

        res.setStatus(errorResponse.getStatusCode().value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding(StandardCharsets.UTF_8.name());

        objectMapper.writeValue(res.getWriter() , errorResponse.getBody());
    }
}
