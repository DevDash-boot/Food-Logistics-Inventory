package com.foodlogistics.common.audit;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.account.user.UserStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "JWT_SECRET=0123456789012345678901234567890123456789012345678901234567890123"
})
@AutoConfigureMockMvc
@Transactional
class AuditLogControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Test
    void 감사로그_목록은_로그인한_조직의_기록만_반환한다() throws Exception {
        Organization organization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "첫 번째 조직")
        );
        User user = userRepository.save(
                new User(null, "audit-user-1", "encoded-password",
                        "감사 사용자", organization, UserStatus.ACTIVE)
        );

        Organization otherOrganization = organizationRepository.save(
                new Organization(null, OrganizationStatus.ACTIVE, "다른 조직")
        );
        User otherUser = userRepository.save(
                new User(null, "audit-user-2", "encoded-password",
                        "다른 사용자", otherOrganization, UserStatus.ACTIVE)
        );

        auditLogRepository.save(AuditLog.create(
                organization, user, "RETURN_INSPECTION_RECORDED",
                "ReturnOrder", 101L, "반품 검수 결과: RESTOCKABLE",
                LocalDateTime.now()
        ));
        auditLogRepository.save(AuditLog.create(
                otherOrganization, otherUser, "OTHER_ACTION",
                "SomeTarget", 202L, "다른 조직 기록",
                LocalDateTime.now()
        ));

        JwtPrincipal principal = new JwtPrincipal(
                user.getId(),
                organization.getId(),
                user.getLoginId(),
                List.of(new SimpleGrantedAuthority("ROLE_ORG_ADMIN"))
        );

        mockMvc.perform(get("/api/audit-logs")
                        .with(authentication(
                                new UsernamePasswordAuthenticationToken(
                                        principal, null, principal.authorities()
                                )
                        ))
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].action")
                        .value("RETURN_INSPECTION_RECORDED"))
                .andExpect(jsonPath("$.data.content[0].targetId").value(101));
    }

    @Test
    void 조직_관리자가_아니면_감사로그_조회는_403_FORBIDDEN() throws Exception {
        JwtPrincipal principal = new JwtPrincipal(
                1L,
                1L,
                "quality-user",
                List.of(new SimpleGrantedAuthority("ROLE_QUALITY_STAFF"))
        );

        mockMvc.perform(get("/api/audit-logs")
                        .with(authentication(
                                new UsernamePasswordAuthenticationToken(
                                        principal, null, principal.authorities()
                                )
                        )))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }
}