package com.foodlogistics.outbound.outboundSetting;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 당일 출고 마감 시각 설정 API
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OutboundSettingApiTest {

    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    OrganizationRepository organizationRepository;

    @Autowired
    UserRepository userRepository;

    private Long organizationId;
    private Long userId;

    @BeforeEach
    void setUp() {
        organizationId = saveOrganization("마감 설정 조직");
        userId = userRepository.save(User.builder()
                .loginId("setting-api-" + organizationId)
                .encodedPassword("test-hash")
                .name("마감 설정 관리자")
                .organization(organizationRepository.getReferenceById(organizationId))
                .build()).getId();
        login(organizationId, "ROLE_ORG_ADMIN");
    }

    @Test
    void 설정이_없으면_기본_마감_시각을_돌려준다() throws Exception {
        expectCutoff("14:00:00");
    }

    @Test
    void 관리자가_저장하고_다시_바꾼_시각이_조회된다() throws Exception {
        change("{\"cutoffTime\":\"15:00\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cutoffTime").value("15:00:00"));
        change("{\"cutoffTime\":\"11:30\"}").andExpect(status().isOk());

        expectCutoff("11:30:00");
    }

    @Test
    void 다른_조직의_설정은_영향을_받지_않는다() throws Exception {
        change("{\"cutoffTime\":\"15:00\"}").andExpect(status().isOk());

        login(saveOrganization("다른 조직"), "ROLE_ORG_ADMIN");

        expectCutoff("14:00:00");
    }

    @Test
    void 조직_관리자가_아니면_조회만_할_수_있다() throws Exception {
        login(organizationId, "ROLE_OUTBOUND_STAFF");

        change("{\"cutoffTime\":\"15:00\"}").andExpect(status().isForbidden());
        expectCutoff("14:00:00");
    }

    @Test
    void 마감_시각이_없으면_400이다() throws Exception {
        change("{}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 시각_형식이_틀리면_400이다() throws Exception {
        change("{\"cutoffTime\":\"25:00\"}").andExpect(status().isBadRequest());
    }

    private Long saveOrganization(String name) {
        return organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, name)).getId();
    }

    private ResultActions change(String body) throws Exception {
        return mockMvc.perform(put("/api/outbound-settings/cutoff")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void expectCutoff(String cutoffTime) throws Exception {
        mockMvc.perform(get("/api/outbound-settings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cutoffTime").value(cutoffTime));
    }

    private void login(Long organizationId, String role) {
        JwtPrincipal principal = new JwtPrincipal(userId, organizationId, "setting-tester",
                List.of(new SimpleGrantedAuthority(role)));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }
}
