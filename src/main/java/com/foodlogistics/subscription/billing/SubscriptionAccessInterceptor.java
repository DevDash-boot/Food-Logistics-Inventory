package com.foodlogistics.subscription.billing;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
@RequiredArgsConstructor
public class SubscriptionAccessInterceptor implements HandlerInterceptor {

    private static final String ORGANIZATION_ID_ATTRIBUTE =
            SubscriptionAccessInterceptor.class.getName() + ".organizationId";

    private final SubscriptionAccessService subscriptionAccessService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String method = request.getMethod();
        if ("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method)) {
            return true;
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof JwtPrincipal principal)) {
            throw new ApiException(ErrorCode.UNAUTHORIZED);
        }
        subscriptionAccessService.assertBusinessAccess(principal.organizationId());
        request.setAttribute(ORGANIZATION_ID_ATTRIBUTE, principal.organizationId());
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, @Nullable Exception e) {
        Object organizationId = request.getAttribute(ORGANIZATION_ID_ATTRIBUTE);
        if (e == null && response.getStatus() >= 200
                && response.getStatus() < 300
                && organizationId instanceof Long id) {
            subscriptionAccessService.recordBusinessMutation(id);
        }
    }
}
