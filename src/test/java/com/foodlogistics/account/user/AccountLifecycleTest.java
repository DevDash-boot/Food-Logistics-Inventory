package com.foodlogistics.account.user;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.auth.RefreshToken;
import com.foodlogistics.account.auth.RefreshTokenRepository;
import com.foodlogistics.common.audit.AuditLog;
import com.foodlogistics.common.audit.AuditLogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.PageRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.http.HttpHeaders.AUTHORIZATION;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class AccountLifecycleTest {
    private static final String PASSWORD = "Test1234";
    private static final String REFRESH = "Refresh-Token";

    @Autowired MockMvc mvc;
    @Autowired JsonMapper json;
    @Autowired UserService users;
    @Autowired UserRepository accounts;
    @Autowired RefreshTokenRepository tokens;
    @Autowired AuditLogRepository auditLogs;

    private UserRes.SignupDto admin;
    private UserRes.CreateUserDto staff;
    private String authorization;

    @BeforeEach
    void setUp() throws Exception {
        String key = UUID.randomUUID().toString();
        admin = users.signup(new UserReq.SignupDto(key, PASSWORD, "관리자", "계정 테스트"));
        staff = users.createUser(principal(), new UserReq.CreateUserDto(
                "staff-" + key, PASSWORD, "입고 직원", Set.of(RoleCode.INBOUND_STAFF, RoleCode.QUALITY_STAFF)));
        authorization = login(admin.loginId()).andExpect(status().isOk())
                .andReturn().getResponse().getHeader(AUTHORIZATION);
    }

    @Test
    void 역할로_검색해도_해당_사용자의_역할을_모두_반환한다() throws Exception {
        mvc.perform(get("/api/users").header(AUTHORIZATION, authorization)
                        .param("roleCode", "INBOUND_STAFF").param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].loginId").value(staff.loginId()))
                .andExpect(jsonPath("$.data.content[0].name").value(staff.name()))
                .andExpect(jsonPath("$.data.content[0].roleCodes")
                        .value(containsInAnyOrder("QUALITY_STAFF", "INBOUND_STAFF")));
        mvc.perform(get("/api/users").header(AUTHORIZATION, authorization)
                        .param("keyword", "입고").param("page", "1").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").isEmpty())
                .andExpect(jsonPath("$.data.totalElements").value(1));
        mvc.perform(get("/api/users").header(AUTHORIZATION, authorization).param("sort", "password,asc"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void 다른_조직의_사용자를_조회하거나_변경할_수_없다() throws Exception {
        var other = users.signup(new UserReq.SignupDto(UUID.randomUUID().toString(), PASSWORD, "타 조직", "다른 조직"));
        mvc.perform(get("/api/users").header(AUTHORIZATION, authorization).param("keyword", other.loginId()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(0));
        change(authorization, other.id(), "status", "INACTIVE").andExpect(status().isNotFound());
        change(authorization, other.id(), "roles", List.of("QUALITY_STAFF")).andExpect(status().isNotFound());
    }

    @Test
    void 비활성화된_관리자는_남은_토큰으로_자신을_되살리거나_직원을_만들_수_없다() throws Exception {
        change(authorization, staff.id(), "roles", List.of("ORG_ADMIN")).andExpect(status().isOk());
        String token = signInStaff().getHeader(AUTHORIZATION);
        change(authorization, staff.id(), "status", "INACTIVE").andExpect(status().isOk());

        send(patch("/api/users/{id}/status", staff.id()).header(AUTHORIZATION, token), Map.of("status", "ACTIVE"))
                .andExpect(status().isForbidden());
        create(token, "blocked-" + UUID.randomUUID()).andExpect(status().isForbidden());

        assertThat(accounts.findById(staff.id()).orElseThrow().getStatus()).isEqualTo(UserStatus.INACTIVE);
        mvc.perform(get("/api/users").header(AUTHORIZATION, authorization))
                .andExpect(jsonPath("$.data.totalElements").value(2));
    }

    @Test
    void 역할이_회수된_관리자는_남은_토큰으로_직원을_만들_수_없다() throws Exception {
        change(authorization, staff.id(), "roles", List.of("ORG_ADMIN")).andExpect(status().isOk());
        String token = signInStaff().getHeader(AUTHORIZATION);
        change(authorization, staff.id(), "roles", List.of("QUALITY_STAFF")).andExpect(status().isOk());

        create(token, "blocked-" + UUID.randomUUID()).andExpect(status().isForbidden());
    }

    @Test
    void 계정_생성과_상태_역할_변경은_바뀐_때에만_감사로그를_남긴다() throws Exception {
        change(authorization, staff.id(), "roles", List.of("OUTBOUND_STAFF")).andExpect(status().isOk());
        change(authorization, staff.id(), "roles", List.of("OUTBOUND_STAFF")).andExpect(status().isOk());
        change(authorization, staff.id(), "status", "INACTIVE").andExpect(status().isOk());
        change(authorization, staff.id(), "status", "INACTIVE").andExpect(status().isOk());

        var logs = auditLogs.searchByOrganization(admin.organizationId(), PageRequest.of(0, 20)).getContent();
        assertThat(logs).filteredOn(log -> log.getAction().startsWith("USER_"))
                .allSatisfy(log -> assertThat(log.getTargetId()).isEqualTo(staff.id()))
                .extracting(AuditLog::getAction, AuditLog::getChangeSummary)
                .containsExactlyInAnyOrder(
                        tuple("USER_CREATED", "직원 생성, 역할 INBOUND_STAFF, QUALITY_STAFF"),
                        tuple("USER_ROLES_CHANGED", "역할 INBOUND_STAFF, QUALITY_STAFF -> OUTBOUND_STAFF"),
                        tuple("USER_STATUS_CHANGED", "계정 상태 ACTIVE -> INACTIVE"));
    }

    private JwtPrincipal principal() {
        return new JwtPrincipal(admin.id(), admin.organizationId(), admin.loginId(), List.of());
    }

    private ResultActions create(String access, String loginId) throws Exception {
        return send(post("/api/users").header(AUTHORIZATION, access),
                Map.of("loginId", loginId, "password", PASSWORD, "name", "신규", "roleCodes", List.of("QUALITY_STAFF")));
    }

    @Test
    void 마지막_관리자와_중복_및_빈_역할을_검증한다() throws Exception {
        change(authorization, admin.id(), "status", "INACTIVE").andExpect(status().isConflict());
        change(authorization, admin.id(), "roles", List.of("QUALITY_STAFF")).andExpect(status().isConflict());
        change(authorization, staff.id(), "roles", List.of()).andExpect(status().isBadRequest());
        change(authorization, staff.id(), "roles", List.of("ORG_ADMIN", "ORG_ADMIN"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DUPLICATE_REQUEST"));
        change(authorization, staff.id(), "roles", List.of("ORG_ADMIN")).andExpect(status().isOk());
        change(authorization, admin.id(), "roles", List.of("QUALITY_STAFF")).andExpect(status().isOk());
    }

    @Test
    void 재발급은_현재_역할을_반영하고_로그아웃은_여러_번_가능하다() throws Exception {
        var session = signInStaff();
        String access = session.getHeader(AUTHORIZATION);
        mvc.perform(get("/api/users").header(AUTHORIZATION, access)).andExpect(status().isForbidden());
        change(access, staff.id(), "roles", List.of("ORG_ADMIN")).andExpect(status().isForbidden());
        change(access, admin.id(), "status", "INACTIVE").andExpect(status().isForbidden());
        change(authorization, staff.id(), "roles", List.of("ORG_ADMIN")).andExpect(status().isOk());

        String old = session.getHeader(REFRESH);
        var renewed = tokenRequest("refresh", old).andExpect(status().isOk())
                .andExpect(header().string(AUTHORIZATION, startsWith("Bearer ")))
                .andReturn().getResponse();
        String next = renewed.getHeader(REFRESH);
        assertThat(next).isNotBlank().isNotEqualTo(old);
        mvc.perform(get("/api/users").header(AUTHORIZATION, renewed.getHeader(AUTHORIZATION)))
                .andExpect(status().isOk());
        assertInvalid(old);
        tokenRequest("logout", next).andExpect(status().isOk());
        tokenRequest("logout", next).andExpect(status().isOk());
        assertInvalid(next);
    }

    @Test
    void 비활성화하면_재활성화해도_이전_모든_세션의_재발급이_거부된다() throws Exception {
        String first = signInStaff().getHeader(REFRESH);
        String second = signInStaff().getHeader(REFRESH);
        change(authorization, staff.id(), "status", "INACTIVE").andExpect(status().isOk());
        login(staff.loginId()).andExpect(status().isUnauthorized());
        change(authorization, staff.id(), "status", "ACTIVE").andExpect(status().isOk());
        assertInvalid(first);
        assertInvalid(second);
        signInStaff();
    }

    @Test
    void 재발급하면_그_시각부터_30분을_다시_센다() throws Exception {
        String old = UUID.randomUUID().toString();
        tokens.save(new RefreshToken(old, accounts.findById(staff.id()).orElseThrow(), Instant.now().plusSeconds(60)));

        String next = tokenRequest("refresh", old).andExpect(status().isOk())
                .andReturn().getResponse().getHeader(REFRESH);

        assertThat(tokens.findAll()).filteredOn(token -> token.getToken().equals(next))
                .singleElement()
                .satisfies(token -> assertThat(token.getExpiredAt())
                        .isAfter(Instant.now().plusSeconds(29 * 60)));
    }

    @Test
    void 만료된_토큰과_빈_요청을_거부한다() throws Exception {
        String expired = UUID.randomUUID().toString();
        tokens.save(new RefreshToken(expired, accounts.findById(staff.id()).orElseThrow(), Instant.now().minusSeconds(1)));
        assertInvalid(expired);
        tokenRequest("refresh", " ").andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @ValueSource(strings = {"login", "refresh"})
    void 비활성화와_동시에_발급된_토큰은_재활성화해도_사용할_수_없다(String action) throws Exception {
        String original = signInStaff().getHeader(REFRESH);
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var issuance = pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                var result = action.equals("login") ? login(staff.loginId()) : tokenRequest("refresh", original);
                return result.andReturn().getResponse();
            });
            barrier.await(5, TimeUnit.SECONDS);
            change(authorization, staff.id(), "status", "INACTIVE").andExpect(status().isOk());
            var response = issuance.get(10, TimeUnit.SECONDS);
            assertThat(response.getStatus()).isIn(200, 401);
            change(authorization, staff.id(), "status", "ACTIVE").andExpect(status().isOk());
            assertInvalid(original);
            if (response.getStatus() == 200) {
                assertInvalid(response.getHeader(REFRESH));
            } else {
                assertThat(response.getHeader(REFRESH)).isNull();
            }
        }
    }

    @Test
    void 같은_토큰을_동시에_재발급하면_한_건만_성공한다() throws Exception {
        String token = signInStaff().getHeader(REFRESH);
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Integer> request = () -> {
                barrier.await(5, TimeUnit.SECONDS);
                return tokenRequest("refresh", token).andReturn().getResponse().getStatus();
            };
            var first = pool.submit(request);
            var second = pool.submit(request);
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200, 401);
        }
    }

    @Test
    void 관리자_재인증은_로그인과_실패를_공유하고_직원에게_영향을_주지_않는다() throws Exception {
        send(post("/api/auth/login"), Map.of("loginId", admin.loginId(), "password", "wrong-password"))
                .andExpect(status().isUnauthorized());
        for (int i = 0; i < 3; i++) {
            wrongAdminPassword("roles", List.of("ORG_ADMIN"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ADMIN_PASSWORD_MISMATCH"))
                    .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("(" + (i + 2) + "/5)")));
        }
        wrongAdminPassword("status", "INACTIVE")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("ADMIN_PASSWORD_LOCKED"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("(5/5)")));
        var locked = accounts.findById(admin.id()).orElseThrow().getLoginLockedUntil();
        assertThat(locked).isBetween(Instant.now().plusSeconds(885), Instant.now().plusSeconds(901));
        login(admin.loginId()).andExpect(status().isUnauthorized());
        change(authorization, staff.id(), "roles", List.of("ORG_ADMIN")).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("(5/5)")));
        change(authorization, staff.id(), "status", "INACTIVE").andExpect(status().isTooManyRequests());
        assertThat(accounts.findById(admin.id()).orElseThrow().getLoginLockedUntil()).isEqualTo(locked);
        assertThat(accounts.findById(staff.id()).orElseThrow().getFailedLoginCount()).isZero();
        var employee = signInStaff();
        change(employee.getHeader(AUTHORIZATION), staff.id(), "roles", List.of("ORG_ADMIN"))
                .andExpect(status().isForbidden());
    }

    @Test
    void 재인증_성공은_연속_실패를_초기화하고_재활성화는_비밀번호가_필요없다() throws Exception {
        wrongAdminPassword("status", "INACTIVE").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("(1/5)")));
        assertThat(accounts.findById(admin.id()).orElseThrow().getFailedLoginCount()).isOne();
        change(authorization, staff.id(), "roles", List.of("QUALITY_STAFF")).andExpect(status().isOk());
        assertThat(accounts.findById(admin.id()).orElseThrow().getFailedLoginCount()).isZero();
        change(authorization, staff.id(), "status", "INACTIVE").andExpect(status().isOk());
        send(patch("/api/users/{id}/status", staff.id()).header(AUTHORIZATION, authorization),
                Map.of("status", "ACTIVE")).andExpect(status().isOk());
    }

    @Test
    void 직원의_비밀번호로는_관리자_확인을_통과할_수_없고_관리자_로그인_성공시_초기화된다() throws Exception {
        String employeePassword = UUID.randomUUID().toString();
        var other = users.createUser(principal(), new UserReq.CreateUserDto(
                "other-" + UUID.randomUUID(), employeePassword, "다른 직원", Set.of(RoleCode.QUALITY_STAFF)));
        send(patch("/api/users/{id}/status", other.id()).header(AUTHORIZATION, authorization),
                Map.of("status", "INACTIVE", "adminPassword", employeePassword))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_PASSWORD_MISMATCH"));
        assertThat(accounts.findById(other.id()).orElseThrow().getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(accounts.findById(admin.id()).orElseThrow().getFailedLoginCount()).isOne();
        login(admin.loginId()).andExpect(status().isOk());
        assertThat(accounts.findById(admin.id()).orElseThrow().getFailedLoginCount()).isZero();
    }

    @Test
    void 비밀번호_누락과_공백은_변경을_차단하고_실패로_세지_않는다() throws Exception {
        send(patch("/api/users/{id}/roles", staff.id()).header(AUTHORIZATION, authorization),
                Map.of("roleCodes", List.of("ORG_ADMIN"))).andExpect(status().isBadRequest());
        send(patch("/api/users/{id}/status", staff.id()).header(AUTHORIZATION, authorization),
                Map.of("status", "INACTIVE", "adminPassword", "   ")).andExpect(status().isBadRequest());
        assertThat(accounts.findById(admin.id()).orElseThrow().getFailedLoginCount()).isZero();
        assertThat(accounts.findById(staff.id()).orElseThrow().getStatus()).isEqualTo(UserStatus.ACTIVE);
    }

    private ResultActions wrongAdminPassword(String path, Object value) throws Exception {
        return send(patch("/api/users/{id}/{path}", staff.id(), path).header(AUTHORIZATION, authorization),
                Map.of(path.equals("roles") ? "roleCodes" : "status", value, "adminPassword", "wrong-password"));
    }

    private MockHttpServletResponse signInStaff() throws Exception {
        return login(staff.loginId()).andExpect(status().isOk()).andExpect(header().exists(REFRESH))
                .andExpect(jsonPath("$.data.refreshToken").doesNotExist()).andReturn().getResponse();
    }

    private ResultActions login(String loginId) throws Exception {
        return send(post("/api/auth/login"), Map.of("loginId", loginId, "password", PASSWORD));
    }

    private ResultActions change(String access, Long id, String path, Object value) throws Exception {
        return send(patch("/api/users/{id}/{path}", id, path).header(AUTHORIZATION, access),
                Map.of(path.equals("roles") ? "roleCodes" : "status", value, "adminPassword", PASSWORD));
    }

    private ResultActions tokenRequest(String action, String token) throws Exception {
        return send(post("/api/auth/" + action), Map.of("refreshToken", token));
    }

    private void assertInvalid(String token) throws Exception {
        tokenRequest("refresh", token).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_INVALID"));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return mvc.perform(request.contentType(APPLICATION_JSON).content(json.writeValueAsString(body)));
    }
}
