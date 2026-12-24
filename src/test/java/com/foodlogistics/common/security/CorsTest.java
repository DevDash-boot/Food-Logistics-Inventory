package com.foodlogistics.common.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.containsStringIgnoringCase;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 다른 출처의 화면(React 개발 서버)이 /api 를 호출할 때의 CORS 처리를 확인한다. (#94)
@SpringBootTest(properties = "cors.allowed-origins=http://localhost:5173")
@AutoConfigureMockMvc
class CorsTest {

    private static final String ALLOWED = "http://localhost:5173";
    private static final String NOT_ALLOWED = "http://evil.example.com";
    private static final String ME = "/api/users/me";

    @Autowired
    MockMvc mockMvc;

    // 브라우저가 실제 요청 전에 토큰 없이 보내는 사전 요청
    private MockHttpServletRequestBuilder preflight(String origin, String method) {
        return options(ME)
                .header(HttpHeaders.ORIGIN, origin)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, method)
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type");
    }

    private void assertRejected(ResultActions result) throws Exception {
        result.andExpect(status().isForbidden())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, containsStringIgnoringCase(MediaType.APPLICATION_JSON_VALUE)))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN))
                .andExpect(jsonPath("$.code").value("CORS_REJECTED"))
                .andExpect(jsonPath("$.message").value("허용되지 않은 출처의 요청입니다."))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.errors", empty()));
    }

    @Test
    void 허용_출처의_사전_요청은_토큰_없이_200과_허용_헤더를_받는다() throws Exception {
        mockMvc.perform(preflight(ALLOWED, "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ALLOWED))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, containsString("GET")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS,
                        containsStringIgnoringCase("authorization")));
    }

    @Test
    void 반품_처리의_Idempotency_Key_헤더를_허용한다() throws Exception {
        mockMvc.perform(options("/api/returns/1/restock")
                        .header(HttpHeaders.ORIGIN, ALLOWED)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type,idempotency-key"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS,
                        containsStringIgnoringCase("idempotency-key")));
    }

    @Test
    void 허용하지_않은_출처는_403_CORS_REJECTED를_받는다() throws Exception {
        assertRejected(mockMvc.perform(preflight(NOT_ALLOWED, "GET")));
        assertRejected(mockMvc.perform(get("/api/health").header(HttpHeaders.ORIGIN, NOT_ALLOWED)));
    }

    @Test
    void 마감_시각_변경의_PUT_사전_요청을_허용한다() throws Exception {
        mockMvc.perform(options("/api/outbound-settings/cutoff")
                        .header(HttpHeaders.ORIGIN, ALLOWED)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "PUT")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, containsString("PUT")));
    }

    @Test
    void 허용하지_않은_메서드의_사전_요청은_403_CORS_REJECTED를_받는다() throws Exception {
        assertRejected(mockMvc.perform(preflight(ALLOWED, "TRACE")));
    }

    @Test
    void Origin_헤더가_없는_요청은_CORS_검사를_하지_않는다() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    // 로그인이 실패해도 CORS 헤더는 붙으므로 계정 없이 확인한다.
    @Test
    void 로그인_응답은_토큰_헤더를_화면에_노출한다() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .header(HttpHeaders.ORIGIN, ALLOWED)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"nobody\",\"password\":\"wrong-password\"}"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ALLOWED))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
                        containsString("Authorization")))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS,
                        containsString("Refresh-Token")));
    }

    @Test
    void 인증_실패_401_응답에도_CORS_헤더가_붙는다() throws Exception {
        mockMvc.perform(get(ME).header(HttpHeaders.ORIGIN, ALLOWED))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ALLOWED));
    }
}
