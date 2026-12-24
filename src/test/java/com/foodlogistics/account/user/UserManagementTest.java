package com.foodlogistics.account.user;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Map;

import tools.jackson.databind.json.JsonMapper;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class UserManagementTest {

    private static final String USERS = "/api/users";
    private static final String PASSWORD = "Test1234";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JsonMapper jsonMapper;

    @Test
    void 직원_비밀번호도_8자부터_특수문자를_허용한다() throws Exception {
        var admin = signupAdmin("employee-password-admin");
        for (String password : new String[]{"Short!1", "A".repeat(73), "Long!123"}) {
            mockMvc.perform(post(USERS).header(HttpHeaders.AUTHORIZATION, admin.authorization())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(employeeBody("employee-password", "직원").replace(PASSWORD, password)))
                    .andExpect(password.length() == 8 ? status().isCreated() : status().isBadRequest());
        }
    }

    @Test
    void 관리자가_255자_로그인_ID와_이름으로_생성한_직원이_본인_정보를_조회한다() throws Exception {
        Admin admin = signupAdmin("user-management-boundary-admin");
        String loginId = "a".repeat(255);
        String name = "김".repeat(255);

        String created = createEmployee(admin.authorization(), loginId, name)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").isNumber())
                .andExpect(jsonPath("$.data.loginId").value(loginId))
                .andExpect(jsonPath("$.data.name").value(name))
                .andExpect(jsonPath("$.data.organizationId").value(equalTo(admin.organizationId()), Long.class))
                .andExpect(jsonPath("$.data.roleCodes").value(contains("INBOUND_STAFF")))
                .andExpect(jsonPath("$.data.password").doesNotHaveJsonPath())
                .andReturn().getResponse().getContentAsString();
        long employeeId = JsonPath.<Number>read(created, "$.data.id").longValue();

        mockMvc.perform(get(USERS + "/me").header(HttpHeaders.AUTHORIZATION, login(loginId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(equalTo(employeeId), Long.class))
                .andExpect(jsonPath("$.data.loginId").value(loginId))
                .andExpect(jsonPath("$.data.name").value(name))
                .andExpect(jsonPath("$.data.organizationId").value(equalTo(admin.organizationId()), Long.class))
                .andExpect(jsonPath("$.data.roleCodes").value(contains("INBOUND_STAFF")))
                .andExpect(jsonPath("$.data.password").doesNotHaveJsonPath());
    }

    @ParameterizedTest
    @ValueSource(strings = {"loginId", "name"})
    void 직원_생성_필드가_256자면_400으로_거부한다(String field) throws Exception {
        Admin admin = signupAdmin("user-management-length-admin-" + field);
        String loginId = field.equals("loginId") ? "b".repeat(256) : "user-management-long-name";
        String name = field.equals("name") ? "김".repeat(256) : "입고 담당자";

        createEmployee(admin.authorization(), loginId, name)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field").value(contains(field)));
    }

    @Test
    void 이미_사용_중인_로그인_ID로_직원을_생성하면_409를_반환한다() throws Exception {
        Admin admin = signupAdmin("user-management-duplicate-admin");
        String loginId = "user-management-duplicate-employee";
        createEmployee(admin.authorization(), loginId, "입고 담당자")
                .andExpect(status().isCreated());

        createEmployee(admin.authorization(), loginId, "다른 직원")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    @Test
    void 다른_조직_ID를_보내도_직원은_관리자_소속_조직에_생성된다() throws Exception {
        Admin admin = signupAdmin("organization-scope-admin");
        Admin otherAdmin = signupAdmin("organization-scope-other-admin");
        String loginId = "organization-scope-employee";

        mockMvc.perform(post(USERS)
                        .header(HttpHeaders.AUTHORIZATION, admin.authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of(
                                "loginId", loginId,
                                "password", PASSWORD,
                                "name", "입고 담당자",
                                "roleCodes", new String[]{"INBOUND_STAFF"},
                                "organizationId", otherAdmin.organizationId()
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.organizationId").value(equalTo(admin.organizationId()), Long.class));

        mockMvc.perform(get(USERS + "/me").header(HttpHeaders.AUTHORIZATION, login(loginId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.organizationId").value(equalTo(admin.organizationId()), Long.class));
    }

    @Test
    void 내_정보_조회에_다른_조직_사용자_ID를_보내도_본인_정보만_반환한다() throws Exception {
        String loginId = "my-info-scope-admin";
        Admin admin = signupAdmin(loginId);
        Admin otherAdmin = signupAdmin("my-info-scope-other-admin");
        String otherProfile = mockMvc.perform(get(USERS + "/me")
                        .header(HttpHeaders.AUTHORIZATION, otherAdmin.authorization()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Number otherUserId = JsonPath.read(otherProfile, "$.data.id");

        mockMvc.perform(get(USERS + "/me")
                        .header(HttpHeaders.AUTHORIZATION, admin.authorization())
                        .param("userId", otherUserId.toString())
                        .param("organizationId", Long.toString(otherAdmin.organizationId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.loginId").value(loginId))
                .andExpect(jsonPath("$.data.organizationId").value(equalTo(admin.organizationId()), Long.class));
    }

    @Test
    void 일반_직원은_다른_직원을_생성할_수_없다() throws Exception {
        Admin admin = signupAdmin("user-management-staff-admin");
        String loginId = "user-management-staff";
        createEmployee(admin.authorization(), loginId, "입고 담당자")
                .andExpect(status().isCreated());

        createEmployee(login(loginId), "user-management-other-staff", "다른 직원")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void 인증_없이_직원_생성이나_내_정보_조회를_할_수_없다() throws Exception {
        mockMvc.perform(post(USERS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(employeeBody("user-management-anonymous", "입고 담당자")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        mockMvc.perform(get(USERS + "/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    private Admin signupAdmin(String loginId) throws Exception {
        String created = mockMvc.perform(post("/api/organizations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of(
                                "loginId", loginId,
                                "password", PASSWORD,
                                "name", "조직 관리자",
                                "organizationName", "직원 관리 테스트 조직"
                        ))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long organizationId = JsonPath.<Number>read(created, "$.data.organizationId").longValue();
        return new Admin(organizationId, login(loginId));
    }

    private String login(String loginId) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(jsonMapper.writeValueAsString(Map.of("loginId", loginId, "password", PASSWORD))))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.AUTHORIZATION, startsWith("Bearer ")))
                .andReturn().getResponse().getHeader(HttpHeaders.AUTHORIZATION);
    }

    private ResultActions createEmployee(String authorization, String loginId, String name) throws Exception {
        return mockMvc.perform(post(USERS)
                .header(HttpHeaders.AUTHORIZATION, authorization)
                .contentType(MediaType.APPLICATION_JSON)
                .content(employeeBody(loginId, name)));
    }

    private String employeeBody(String loginId, String name) {
        return jsonMapper.writeValueAsString(Map.of(
                "loginId", loginId,
                "password", PASSWORD,
                "name", name,
                "roleCodes", new String[]{"INBOUND_STAFF"}
        ));
    }

    private record Admin(long organizationId, String authorization) {}
}
