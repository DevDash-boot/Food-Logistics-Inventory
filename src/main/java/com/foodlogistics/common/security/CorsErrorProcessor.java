package com.foodlogistics.common.security;

import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.ErrorResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.cors.DefaultCorsProcessor;
import org.springframework.http.server.ServerHttpResponse;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

// 허용되지 않은 출처·메서드·헤더의 거절 응답을 공통 오류 형식(CORS_REJECTED)으로 바꾼다. (#94)
@RequiredArgsConstructor
public class CorsErrorProcessor extends DefaultCorsProcessor {
    private final ObjectMapper objectMapper;

    @Override
    protected void rejectRequest(ServerHttpResponse response) throws IOException{
        ErrorCode errorCode = ErrorCode.CORS_REJECTED;
        response.setStatusCode(errorCode.getStatus());
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        objectMapper.writeValue(response.getBody(), ErrorResponse.fail(errorCode).getBody());
        response.flush();
    }
}