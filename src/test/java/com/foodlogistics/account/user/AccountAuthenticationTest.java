package com.foodlogistics.account.user;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class AccountAuthenticationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    UserRepository userRepository;

    @Autowired
    UserRoleRepository userRoleRepository;

    @Test
    void 로그인_화면은_인증_없이_열린다() throws Exception {
        mockMvc.perform(get("/login").accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(ints = {4, 72})
    void 가입한_관리자가_비밀번호_경계값으로_로그인해_토큰으로_인증한다(int passwordLength) throws Exception {
        String loginId = "signup-flow-admin-" + passwordLength;
        String password = "A".repeat(passwordLength);
        signup(loginId, password, "테스트 조직")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").isNumber());

        Long userId = userRepository.findByLoginId(loginId).orElseThrow().getId();
        assertThat(userRoleRepository.findRoleCodesByUserId(userId)).containsExactly(RoleCode.ORG_ADMIN);

        String accessToken = login(loginId, password)
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.AUTHORIZATION, startsWith("Bearer ")))
                .andExpect(jsonPath("$.data.id").value(equalTo(userId), Long.class))
                .andExpect(jsonPath("$.data.loginId").value(loginId))
                .andExpect(jsonPath("$.data.name").value("가입 관리자"))
                .andReturn().getResponse().getHeader(HttpHeaders.AUTHORIZATION);

        mockMvc.perform(get("/api/no-such-path"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mockMvc.perform(get("/api/no-such-path").header(HttpHeaders.AUTHORIZATION, accessToken))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @MethodSource("invalidSignupPasswords")
    void 가입_비밀번호가_허용_문자나_길이_규칙을_위반하면_거부한다(String password) throws Exception {
        signup("invalid-password-admin", password, "검증 테스트 조직")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("password")));
    }

    private static Stream<String> invalidSignupPasswords() {
        return Stream.of("", "Abc", "A".repeat(73), "Letter!", "한글Letters");
    }

    @Test
    void 다른_조직으로_가입해도_이미_있는_로그인_ID는_거부한다() throws Exception {
        String loginId = "duplicate-signup-admin";
        signup(loginId, "Letters", "첫 번째 조직").andExpect(status().isCreated());

        signup(loginId, "Letters", "두 번째 조직")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    @Test
    void 잘못된_비밀번호로_로그인하면_토큰을_발급하지_않는다() throws Exception {
        String loginId = "wrong-password-admin";
        signup(loginId, "Letters", "로그인 테스트 조직").andExpect(status().isCreated());

        login(loginId, "Invalid")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("LOGIN_FAILED"))
                .andExpect(header().doesNotExist(HttpHeaders.AUTHORIZATION));
    }

    private ResultActions signup(String loginId, String password, String organizationName) throws Exception {
        return mockMvc.perform(post("/api/organizations")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "loginId": "%s",
                          "password": "%s",
                          "name": "가입 관리자",
                          "organizationName": "%s"
                        }
                        """.formatted(loginId, password, organizationName)));
    }

    private ResultActions login(String loginId, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"loginId": "%s", "password": "%s"}
                        """.formatted(loginId, password)));
    }
}
