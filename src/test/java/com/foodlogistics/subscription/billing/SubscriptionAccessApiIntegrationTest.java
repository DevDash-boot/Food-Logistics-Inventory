package com.foodlogistics.subscription.billing;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;

@SpringBootTest(properties = {
        "JWT_SECRET=0123456789012345678901234567890123456789012345678901234567890123"
})
@AutoConfigureMockMvc
class SubscriptionAccessApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    @Test
    void inventoryDeleteIsBlockedWithoutValidSubscription() throws Exception {
        blockAccessForOrganization(1L);

        mockMvc.perform(delete("/api/products/1")
                        .with(authentication(authenticationWithRole("INVENTORY_STAFF"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_REQUIRED"));

        verify(subscriptionAccessService).assertBusinessAccess(1L);
    }


    @Test
    void inboundMutationIsBlockedWithoutValidSubscription() throws Exception {
        blockAccessForOrganization(1L);

        mockMvc.perform(post("/api/inbound-orders")
                        .with(authentication(authenticationWithRole("INBOUND_STAFF")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_REQUIRED"));

        verify(subscriptionAccessService).assertBusinessAccess(1L);
    }

    @Test
    void inventoryMutationIsBlockedWithoutValidSubscription() throws Exception {
        blockAccessForOrganization(1L);

        mockMvc.perform(post("/api/product-categories")
                        .with(authentication(authenticationWithRole("INVENTORY_STAFF")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_REQUIRED"));

        verify(subscriptionAccessService).assertBusinessAccess(1L);
    }

    @Test
    void outboundMutationIsBlockedWithoutValidSubscription() throws Exception {
        blockAccessForOrganization(1L);

        mockMvc.perform(post("/api/outbound-orders")
                        .with(authentication(authenticationWithRole("OUTBOUND_STAFF")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_REQUIRED"));

        verify(subscriptionAccessService).assertBusinessAccess(1L);
    }

    @Test
    void returnMutationIsBlockedWithoutValidSubscription() throws Exception {
        blockAccessForOrganization(1L);

        mockMvc.perform(post("/api/returns")
                        .with(authentication(authenticationWithRole("QUALITY_STAFF")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_REQUIRED"));

        verify(subscriptionAccessService).assertBusinessAccess(1L);
    }

    @Test
    void inventoryMovementIsBlockedWithoutValidSubscription() throws Exception {
        blockAccessForOrganization(1L);

        mockMvc.perform(post("/api/inventory/movements")
                        .with(authentication(authenticationWithRole("INVENTORY_STAFF")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_REQUIRED"));

        verify(subscriptionAccessService).assertBusinessAccess(1L);
    }

    @Test
    void stocktakeIsBlockedWithoutValidSubscription() throws Exception {
        blockAccessForOrganization(1L);

        mockMvc.perform(post("/api/stocktakes")
                        .with(authentication(authenticationWithRole("INVENTORY_STAFF")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SUBSCRIPTION_REQUIRED"));

        verify(subscriptionAccessService).assertBusinessAccess(1L);
    }

    @Test
    void inboundGetIsAllowedWithoutSubscriptionCheck() throws Exception {
        mockMvc.perform(get("/api/inbound-orders")
                        .with(authentication(authenticationWithRole("INBOUND_STAFF"))))
                .andExpect(status().isOk());

        verifyNoInteractions(subscriptionAccessService);
    }

    private void blockAccessForOrganization(Long organizationId) {
        doThrow(new ApiException(ErrorCode.SUBSCRIPTION_REQUIRED))
                .when(subscriptionAccessService)
                .assertBusinessAccess(organizationId);
    }

    private UsernamePasswordAuthenticationToken authenticationWithRole(String role) {
        JwtPrincipal principal = new JwtPrincipal(
                1L,
                1L,
                "subscription-access-tester",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))
        );

        return new UsernamePasswordAuthenticationToken(
                principal,
                null,
                principal.authorities()
        );
    }
}