package com.foodlogistics.subscription.billing;

import com.foodlogistics.account.auth.JwtPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class SubscriptionAccessInterceptorTest {

    @Mock
    private SubscriptionAccessService subscriptionAccessService;

    @InjectMocks
    private SubscriptionAccessInterceptor interceptor;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void deleteRequestChecksSubscriptionAndRecordsUseAfterSuccess() throws Exception {
        setAuthenticatedPrincipal();

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("DELETE");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(interceptor.preHandle(request, response, new Object())).isTrue();

        response.setStatus(200);
        interceptor.afterCompletion(request, response, new Object(), null);

        verify(subscriptionAccessService).assertBusinessAccess(10L);
        verify(subscriptionAccessService).recordBusinessMutation(10L);
    }


    @Test
    void postRequestChecksSubscriptionAndRecordsUseAfterSuccess() throws Exception {
        setAuthenticatedPrincipal();

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("POST");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(interceptor.preHandle(request, response, new Object())).isTrue();

        response.setStatus(201);
        interceptor.afterCompletion(request, response, new Object(), null);

        verify(subscriptionAccessService).assertBusinessAccess(10L);
        verify(subscriptionAccessService).recordBusinessMutation(10L);
    }

    @Test
    void patchRequestDoesNotRecordUseAfterFailureResponse() throws Exception {
        setAuthenticatedPrincipal();

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("PATCH");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(interceptor.preHandle(request, response, new Object())).isTrue();

        response.setStatus(403);
        interceptor.afterCompletion(request, response, new Object(), null);

        verify(subscriptionAccessService).assertBusinessAccess(10L);
        verifyNoInteractionsAfterAccessCheck();
    }

    @Test
    void getRequestSkipsSubscriptionCheck() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setMethod("GET");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(interceptor.preHandle(request, response, new Object())).isTrue();

        interceptor.afterCompletion(request, response, new Object(), null);

        verifyNoInteractions(subscriptionAccessService);
    }

    private void setAuthenticatedPrincipal() {
        JwtPrincipal principal = new JwtPrincipal(20L, 10L, "test-user", List.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, "token", List.of())
        );
    }

    private void verifyNoInteractionsAfterAccessCheck() {
        org.mockito.Mockito.verify(subscriptionAccessService, org.mockito.Mockito.never())
                .recordBusinessMutation(10L);
    }
}