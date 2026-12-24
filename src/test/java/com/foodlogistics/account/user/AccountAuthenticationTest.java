package com.foodlogistics.account.user;

import java.time.Duration;
import java.time.Instant;
import java.util.stream.Stream;

import com.foodlogistics.account.auth.JwtUtil;
import com.foodlogistics.account.auth.LoginUser;
import com.foodlogistics.account.auth.LoginUserService;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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

    @Autowired
    OrganizationRepository organizationRepository;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    LoginUserService loginUserService;

    @Value("${jwt.secret}")
    String jwtSecret;

    @Value("${jwt.issuer}")
    String jwtIssuer;

    @Test
    void 로그인_화면은_인증_없이_열린다() throws Exception {
        mockMvc.perform(get("/login").accept(MediaType.TEXT_HTML))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(ints = {8, 72})
    void 가입한_관리자가_비밀번호_경계값으로_로그인해_토큰으로_인증한다(int passwordLength) throws Exception {
        String loginId = "signup-flow-admin-" + passwordLength;
        String password = "A".repeat(passwordLength - 1) + "!";
        signup(loginId, password, "테스트 조직")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").isNumber());

        Long userId = userRepository.findByLoginId(loginId).orElseThrow().getId();
        assertThat(userRoleRepository.findRoleCodesByUserId(userId)).containsExactly(RoleCode.ORG_ADMIN);

        String accessToken = login(loginId, password)
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getRequest().getSession(false)).isNull())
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
        return Stream.of("", "Abc", "1234", "A".repeat(73), "Letter!", "한글Letters");
    }

    @Test
    void 가입_필드가_255자이면_허용하고_초과하면_필드별_오류를_반환한다() throws Exception {
        String limit = "x".repeat(255);
        String body = """
                {"loginId":"%s","password":"Signup!1","name":"%s","organizationName":"%s"}
                """;
        mockMvc.perform(post("/api/organizations").contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(limit, limit, limit)))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/api/organizations").contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted("x".repeat(300), limit + "a", limit + "b")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("loginId")))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("name")))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("organizationName")));
    }

    @Test
    void 로그인_성공은_실패를_초기화하고_연속_5회_실패하면_정상_비밀번호도_거부한다() throws Exception {
        String id = "login-limit-admin";
        signup(id, "Correct!", "제한 테스트").andExpect(status().isCreated());
        login("missing-login-limit", "Invalid!").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("LOGIN_FAILED"));
        login(id, "Invalid!").andExpect(status().isUnauthorized());
        login(id, "Correct!").andExpect(status().isOk());
        assertThat(userRepository.findByLoginId(id).orElseThrow().getFailedLoginCount()).isZero();
        for (int i = 0; i < 5; i++) {
            login(id, "Invalid!").andExpect(status().isUnauthorized());
        }
        login(id, "Correct!").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("LOGIN_FAILED"))
                .andExpect(header().doesNotExist(HttpHeaders.AUTHORIZATION))
                .andExpect(header().doesNotExist("Refresh-Token"));
        assertThat(userRepository.findByLoginId(id).orElseThrow().isLoginLocked(Instant.now())).isTrue();
    }

    @Test
    void 잠금_중_재시도로_시간이_늘어나지_않고_15분_경계에서_해제된다() {
        User user = new User();
        Instant now = Instant.parse("2026-12-24T00:00:00Z");
        for (int i = 0; i < 5; i++) user.recordLoginFailure(now);
        user.recordLoginFailure(now.plusSeconds(899));
        assertThat(user.isLoginLocked(now.plusSeconds(899))).isTrue();
        assertThat(user.isLoginLocked(now.plusSeconds(900))).isFalse();
        user.recordLoginFailure(now.plusSeconds(900));
        assertThat(user.getFailedLoginCount()).isOne();
        assertThat(user.getLoginLockedUntil()).isNull();
    }

    @Test
    void 다른_조직으로_가입해도_이미_있는_로그인_ID는_거부한다() throws Exception {
        String loginId = "duplicate-signup-admin";
        signup(loginId, "Letters!", "첫 번째 조직").andExpect(status().isCreated());

        signup(loginId, "Letters!", "두 번째 조직")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    @Test
    void 잘못된_비밀번호로_로그인하면_토큰을_발급하지_않는다() throws Exception {
        String loginId = "wrong-password-admin";
        signup(loginId, "Letters!", "로그인 테스트 조직").andExpect(status().isCreated());

        login(loginId, "Invalid")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("LOGIN_FAILED"))
                .andExpect(header().doesNotExist(HttpHeaders.AUTHORIZATION));
    }

    @Test
    void 비활성_계정은_비밀번호가_맞아도_로그인할_수_없다() throws Exception {
        String loginId = "inactive-account-login";
        String password = "Test1234";
        Organization organization = organizationRepository.save(new Organization("비활성 계정 테스트 조직"));
        userRepository.save(new User(null, loginId, passwordEncoder.encode(password),
                "비활성 사용자", organization, UserStatus.INACTIVE));

        login(loginId, password)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(header().doesNotExist(HttpHeaders.AUTHORIZATION));
    }

    @Test
    void 만료된_액세스_토큰은_ACCESS_TOKEN_EXPIRED를_반환한다() throws Exception {
        LoginUser user = createTokenTestUser("expired-refreshToken-admin");
        String token = new JwtUtil(jwtSecret, Duration.ofMinutes(-1), jwtIssuer).createAccessToken(user);

        expectUnauthorizedToken(token, "ACCESS_TOKEN_EXPIRED");
    }

    @Test
    void 서명이_다른_액세스_토큰은_UNAUTHORIZED를_반환한다() throws Exception {
        LoginUser user = createTokenTestUser("wrong-signature-admin");
        String token = new JwtUtil(jwtSecret + "-different", Duration.ofMinutes(30), jwtIssuer)
                .createAccessToken(user);

        expectUnauthorizedToken(token, "UNAUTHORIZED");
    }

    @Test
    void 형식이_잘못된_액세스_토큰은_UNAUTHORIZED를_반환한다() throws Exception {
        expectUnauthorizedToken("Bearer malformed-refreshToken", "UNAUTHORIZED");
    }

    private LoginUser createTokenTestUser(String loginId) throws Exception {
        signup(loginId, "Test1234", "토큰 검증 테스트 조직").andExpect(status().isCreated());
        return (LoginUser) loginUserService.loadUserByUsername(loginId);
    }

    private void expectUnauthorizedToken(String token, String code) throws Exception {
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value(code));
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
