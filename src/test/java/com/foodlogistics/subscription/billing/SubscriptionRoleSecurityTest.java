package com.foodlogistics.subscription.billing;

import com.foodlogistics.account.auth.JwtPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "JWT_SECRET=0123456789012345678901234567890123456789012345678901234567890123"
})
@AutoConfigureMockMvc
class SubscriptionRoleSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void nonAdminCannotCancelSubscription() throws Exception {
        mockMvc.perform(post("/api/subscriptions/1/cancel")
                        .with(authentication(outboundStaffAuthentication())))
                .andExpect(status().isForbidden());
    }

    @Test
    void nonAdminCannotResumeSubscription() throws Exception {
        mockMvc.perform(post("/api/subscriptions/1/resume")
                        .with(authentication(outboundStaffAuthentication())))
                .andExpect(status().isForbidden());
    }

    @Test
    void nonAdminCannotRefundPayment() throws Exception {
        mockMvc.perform(post("/api/payments/1/refund")
                        .with(authentication(outboundStaffAuthentication()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"reason": "권한 테스트"}
                                """))
                .andExpect(status().isForbidden());
    }

    // 출고 담당자는 로그인했지만 구독·결제 관리자인 ORG_ADMIN은 아니다.
    private UsernamePasswordAuthenticationToken outboundStaffAuthentication() {
        JwtPrincipal principal = new JwtPrincipal(
                1L,
                1L,
                "subscription-role-tester",
                List.of(new SimpleGrantedAuthority("ROLE_OUTBOUND_STAFF"))
        );

        return new UsernamePasswordAuthenticationToken(
                principal,
                null,
                principal.authorities()
        );
    }
}