package com.foodlogistics.common.response;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.OffsetDateTime;
import java.time.ZoneId;

public record ApiResponse<T>(T data, String message, OffsetDateTime timestamp) {

    private static final String SUCCESS_MESSAGE = "성공";
    private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    // 200 OK + 본문
    public static <A> ResponseEntity<ApiResponse<A>> ok(A body) {
        return ResponseEntity.ok(of(body));
    }

    // 200 OK + data: null
    public static ResponseEntity<ApiResponse<Void>> ok() {
        return ResponseEntity.ok(of(null));
    }

    // 201 Created + 본문 (등록 API용)
    public static <A> ResponseEntity<ApiResponse<A>> created(A body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(of(body));
    }

    // 성공 응답 본문을 만드는 공통 메서드. message는 "성공" 고정, timestamp는 Asia/Seoul 기준이다.
    private static <A> ApiResponse<A> of(A body) {
        return new ApiResponse<>(body, SUCCESS_MESSAGE, OffsetDateTime.now(ZONE));
    }
}
