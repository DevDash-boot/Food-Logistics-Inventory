package com.foodlogistics.common.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum ErrorCode {
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "요청 값이 올바르지 않습니다."),  // 400
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "잘못된 요청입니다."),  // 400
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."),   // 401
    LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "아이디 또는 패스워드가 틀립니다"), // 401
    ACCESS_TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED , "토큰이 만료되었습니다") , // 401
    REFRESH_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "토큰이 만료되었습니다. 재로그인이 필요합니다."), // 401 - refresh 토큰이 없거나 만료·사용·폐기됨
    FORBIDDEN(HttpStatus.FORBIDDEN, "권한이 없습니다."),   // 403
    ADMIN_PASSWORD_MISMATCH(HttpStatus.FORBIDDEN, "현재 관리자의 비밀번호가 일치하지 않습니다."),
    ADMIN_PASSWORD_LOCKED(HttpStatus.TOO_MANY_REQUESTS, "5번째 실패 시점부터 15분간 로그인과 관리자 비밀번호 확인이 제한됩니다."),
    CORS_REJECTED(HttpStatus.FORBIDDEN, "허용되지 않은 출처의 요청입니다."),  // 403
    SUBSCRIPTION_REQUIRED(HttpStatus.FORBIDDEN, "구독이 유효하지 않습니다."), // 403
    NOT_FOUND(HttpStatus.NOT_FOUND, "요청한 대상을 찾을 수 없습니다."),  // 404
    NOT_FOUND_USER(HttpStatus.NOT_FOUND, "계정이 존재하지 않습니다."), // 404
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "지원하지 않는 요청 방식입니다."), // 405
    NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE, "요청한 응답 형식을 제공할 수 없습니다."), // 406
    MEDIA_TYPE_NOT_SUPPORTED(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "지원하지 않는 요청 본문 형식입니다."), // 415
    CONFLICT(HttpStatus.CONFLICT, "요청이 현재 상태와 충돌합니다."), // 409
    INVALID_STATE(HttpStatus.CONFLICT, "현재 상태에서 허용되지 않습니다."),   // 409
    DUPLICATE_REQUEST(HttpStatus.CONFLICT, "중복 요청입니다."),    // 409
    INSUFFICIENT_STOCK(HttpStatus.CONFLICT, "가용 재고가 부족합니다."),   // 409
    AI_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "AI 도우미를 사용할 수 없습니다. 잠시 후 다시 시도해 주세요."), // 503
    PAYMENT_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "결제 서비스에 연결할 수 없습니다. 잠시 후 다시 시도해 주세요."),
    INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다. 관리자에게 문의하세요."); // 500

    private final HttpStatus status;
    private final String message;
}
