package com.foodlogistics.outbound;

import com.foodlogistics.account.auth.JwtPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 검색 조건 쿼리 파라미터의 타입이 틀리면 INVALID_REQUEST와 한국어 사유로 응답한다. (#14)
@SpringBootTest
@AutoConfigureMockMvc
class QueryParamTypeMismatchTest {

    @Autowired
    MockMvc mockMvc;

    @BeforeEach
    void login() {
        JwtPrincipal principal = new JwtPrincipal(1L, 1L, "type-tester", List.of());
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    @ParameterizedTest
    @CsvSource({
            "/api/outbound-orders, status, NOPE",
            "/api/outbound-orders, from, abc",
            "/api/outbound-orders, to, 2026-13-01",
            "/api/customers, active, abc"
    })
    void 타입이_틀린_검색_조건은_400_INVALID_REQUEST다(String path, String name, String value) throws Exception {
        mockMvc.perform(get(path).param(name, value))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.errors[0].field").value(name))
                .andExpect(jsonPath("$.errors[0].reason").value("형식이 올바르지 않습니다."));
    }
}
