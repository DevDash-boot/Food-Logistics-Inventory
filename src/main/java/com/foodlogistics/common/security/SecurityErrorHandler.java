package com.foodlogistics.common.security;

import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.exceptions.TokenExpiredException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.common.response.ErrorResponse;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Component
@RequiredArgsConstructor
public class SecurityErrorHandler implements AuthenticationEntryPoint , AccessDeniedHandler {
    private final ObjectMapper objectMapper;

    private void errorWriter(HttpServletResponse res , ErrorCode errorCode) throws IOException {
        ResponseEntity<ErrorResponse> responseEntity = ErrorResponse.fail(errorCode);

        res.setStatus(responseEntity.getStatusCode().value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding(StandardCharsets.UTF_8.name());

        objectMapper.writeValue(res.getWriter() , responseEntity.getBody());
    }

    // 401 - 인증 필요
    @Override
    public void commence(HttpServletRequest req ,
                         HttpServletResponse res,
                         AuthenticationException authException) throws IOException, ServletException {
        Object exception = req.getAttribute(JWTVerificationException.class.getName());
        ErrorCode errorCode;

        // 검증 실패시 - JwtFilter에서 저장한 속성을 꺼내 토큰만료 /
        errorCode = exception instanceof TokenExpiredException ? ErrorCode.ACCESS_TOKEN_EXPIRED : ErrorCode.UNAUTHORIZED;

        errorWriter(res , errorCode);
    }

    // 403 - 인증된 사용자의 권한 부족
    @Override
    public void handle(HttpServletRequest req,
                       HttpServletResponse res,
                       AccessDeniedException accessDeniedException) throws IOException, ServletException {
        errorWriter(res , ErrorCode.FORBIDDEN);
    }
}
