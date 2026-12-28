package com.foodlogistics.subscription.billing;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.HandlerExecutionChain;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.web.util.ServletRequestPathUtils;

import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

// 업무 변경 API에 구독 인터셉터가 등록되어 있는지 검사한다.
@SpringBootTest
class SubscriptionInterceptorCoverageTest {

    private static final Set<RequestMethod> MUTATIONS = Set.of(
            RequestMethod.POST, RequestMethod.PUT, RequestMethod.PATCH, RequestMethod.DELETE);

    // 구독 없이 이용해야 하는 인증·결제·게시판 등의 API다.
    private static final Set<String> EXCLUDED_PREFIXES = Set.of(
            "/api/auth", "/api/organizations", "/api/users", "/api/subscriptions",
            "/api/payments", "/api/handovers", "/api/notices", "/api/assistant");

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    @Autowired
    private SubscriptionAccessInterceptor interceptor;

    @Test
    void 모든_업무_변경_API에_구독_인터셉터가_적용된다() throws Exception {
        TreeSet<String> missing = new TreeSet<>();
        int checked = 0;
        for (RequestMappingInfo mapping : mappings.getHandlerMethods().keySet()) {
            if (mapping.getPathPatternsCondition() == null) {
                continue;
            }
            for (String pattern : mapping.getPathPatternsCondition().getPatternValues()) {
                if (!pattern.startsWith("/api/") || EXCLUDED_PREFIXES.stream()
                        .anyMatch(prefix -> pattern.equals(prefix) || pattern.startsWith(prefix + "/"))) {
                    continue;
                }
                Set<RequestMethod> methods = mapping.getMethodsCondition().getMethods();
                if (methods.isEmpty()) {
                    missing.add("HTTP 메서드 미지정 " + pattern);
                    continue;
                }
                for (RequestMethod method : methods) {
                    if (!MUTATIONS.contains(method)) {
                        continue;
                    }
                    checked++;
                    String path = pattern.replaceAll("\\{[^}]+}", "1");
                    MockHttpServletRequest request = new MockHttpServletRequest(method.name(), path);
                    request.setContentType("application/json");
                    ServletRequestPathUtils.parseAndCache(request);
                    HandlerExecutionChain chain = mappings.getHandler(request);
                    if (chain == null || chain.getInterceptors() == null
                            || Arrays.stream(chain.getInterceptors()).noneMatch(item -> item == interceptor)) {
                        missing.add(method + " " + pattern);
                    }
                }
            }
        }
        assertThat(checked).isPositive();
        assertThat(missing).as("구독 인터셉터가 없는 변경 API").isEmpty();
    }
}
