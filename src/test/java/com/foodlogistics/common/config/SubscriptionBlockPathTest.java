package com.foodlogistics.common.config;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;

import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 구독이 만료된 조직은 출고의 모든 변경 API가 막힌다.
@SpringBootTest
@AutoConfigureMockMvc
class SubscriptionBlockPathTest {

    @MockitoBean
    SubscriptionAccessService subscriptionAccessService;

    @Autowired
    MockMvc mockMvc;

    @Test
    void 묶음_피킹_리콜_출고_설정_변경도_막는다() throws Exception {
        TestSecurityContextHolder.setAuthentication(new UsernamePasswordAuthenticationToken(
                new JwtPrincipal(1L, 1L, "blocked", List.of()), null,
                List.of(new SimpleGrantedAuthority("ROLE_ORG_ADMIN"))));
        doThrow(new ApiException(ErrorCode.SUBSCRIPTION_REQUIRED))
                .when(subscriptionAccessService).assertBusinessAccess(1L);

        blocked(post("/api/picking-waves").content("{\"taskIds\":[1,2]}"));
        blocked(post("/api/picking-waves/1/start"));
        blocked(delete("/api/picking-waves/1/tasks/1"));
        blocked(post("/api/lot-recalls").content("{\"lotId\":1,\"reason\":\"r\"}"));
        blocked(put("/api/outbound-settings/cutoff").content("{\"cutoffTime\":\"14:00\"}"));
    }

    private void blocked(MockHttpServletRequestBuilder request) throws Exception {
        mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_REQUIRED"));
    }
}
