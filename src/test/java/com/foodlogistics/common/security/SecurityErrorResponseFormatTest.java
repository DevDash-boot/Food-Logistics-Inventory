package com.foodlogistics.common.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.foodlogistics.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.hamcrest.Matchers.containsStringIgnoringCase;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 인증·인가 실패(401·403)가 컨트롤러의 에러 응답과 같은 공통 형식으로 나가는지 확인한다. (#14, #13 연계)
// 401·403은 컨트롤러에 도달하기 전에 보안 필터에서 만들어지므로 GlobalExceptionHandler 와 별도로 검증한다.
@SpringBootTest
@AutoConfigureMockMvc
class SecurityErrorResponseFormatTest {

    private static final String ME = "/api/users/me";
    private static final String USERS = "/api/users";

    @Autowired
    MockMvc mockMvc;

    @Value("${jwt.secret}")
    String secret;

    @Value("${jwt.issuer}")
    String issuer;

    // 서명이 맞는 토큰을 직접 만든다. 만료 시각과 역할을 바꿔 가며 쓴다.
    private String token(String signingSecret, Instant expiresAt, String... roles) {
        return "Bearer " + JWT.create()
                .withSubject("1")
                .withClaim("loginId", "format-tester")
                .withClaim("organizationId", 1L)
                .withArrayClaim("roles", roles)
                .withIssuer(issuer)
                .withIssuedAt(Instant.now().minus(1, ChronoUnit.HOURS))
                .withExpiresAt(expiresAt)
                .sign(Algorithm.HMAC512(signingSecret));
    }

    // 공통 에러 형식: JSON + UTF-8, code·message·timestamp·errors(빈 배열)
    private void assertErrorFormat(ResultActions result, ErrorCode errorCode) throws Exception {
        result.andExpect(status().is(errorCode.getStatus().value()))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsStringIgnoringCase(MediaType.APPLICATION_JSON_VALUE)))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsStringIgnoringCase("charset=UTF-8")))
                .andExpect(jsonPath("$.code").value(errorCode.name()))
                .andExpect(jsonPath("$.message").value(errorCode.getMessage()))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.errors").isArray())
                .andExpect(jsonPath("$.errors", empty()));
    }

    @Test
    void 토큰_없이_호출하면_401_UNAUTHORIZED를_공통_형식으로_준다() throws Exception {
        assertErrorFormat(mockMvc.perform(get(ME)), ErrorCode.UNAUTHORIZED);
    }

    @Test
    void 서명이_틀린_토큰은_401_UNAUTHORIZED를_준다() throws Exception {
        String forged = token("another-secret-key-that-the-server-does-not-know-0123456789",
                Instant.now().plus(1, ChronoUnit.HOURS), "ORG_ADMIN");

        assertErrorFormat(mockMvc.perform(get(ME).header(HttpHeaders.AUTHORIZATION, forged)), ErrorCode.UNAUTHORIZED);
    }

    @Test
    void 형식이_깨진_토큰은_401_UNAUTHORIZED를_준다() throws Exception {
        assertErrorFormat(mockMvc.perform(get(ME).header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt")),
                ErrorCode.UNAUTHORIZED);
    }

    @Test
    void 만료된_토큰은_401_ACCESS_TOKEN_EXPIRED를_준다() throws Exception {
        String expired = token(secret, Instant.now().minus(1, ChronoUnit.MINUTES), "ORG_ADMIN");

        assertErrorFormat(mockMvc.perform(get(ME).header(HttpHeaders.AUTHORIZATION, expired)),
                ErrorCode.ACCESS_TOKEN_EXPIRED);
    }

    @Test
    void 관리자_전용_API를_일반_직원이_호출하면_403_FORBIDDEN을_공통_형식으로_준다() throws Exception {
        String staff = token(secret, Instant.now().plus(1, ChronoUnit.HOURS), "INBOUND_STAFF");

        assertErrorFormat(mockMvc.perform(post(USERS)
                        .header(HttpHeaders.AUTHORIZATION, staff)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")),
                ErrorCode.FORBIDDEN);
    }

    @Test
    void 역할이_없는_사용자도_관리자_전용_API는_403이다() throws Exception {
        String noRole = token(secret, Instant.now().plus(1, ChronoUnit.HOURS));

        assertErrorFormat(mockMvc.perform(post(USERS)
                        .header(HttpHeaders.AUTHORIZATION, noRole)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")),
                ErrorCode.FORBIDDEN);
    }
}
