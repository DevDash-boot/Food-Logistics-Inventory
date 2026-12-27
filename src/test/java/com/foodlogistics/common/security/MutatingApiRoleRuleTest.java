package com.foodlogistics.common.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

// 모든 /api/** 변경 API(POST·PUT·PATCH·DELETE)에 역할 규칙이 있는지 확인한다. (#13 13-1)
// 어떤 규칙에도 없는 역할로 호출했을 때 403 FORBIDDEN이 아니면 역할 규칙이 빠진 것으로 본다.
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MutatingApiRoleRuleTest {

    private static final Set<RequestMethod> MUTATING =
            Set.of(RequestMethod.POST, RequestMethod.PUT, RequestMethod.PATCH, RequestMethod.DELETE);

    // 역할 규칙이 없어도 되는 변경 API, 키는 "메서드 경로패턴"
    private static final Map<String, String> EXCEPTIONS = Map.of(
            "POST /api/auth/login", "로그인 전 공개",
            "POST /api/auth/refresh", "access 토큰 만료 후에도 본문의 refresh 토큰을 검증해 재발급",
            "POST /api/auth/logout", "역할과 관계없이 본문에 전달한 refresh 토큰을 폐기",
            "POST /api/organizations", "조직 가입 공개",
            "POST /api/payments/webhook", "포트원 웹훅 공개"
    );

    // 로그인 사용자 전체에게 열린 경로 접두어, 작성자 검사는 Service
    private static final Set<String> OPEN_PREFIXES = Set.of("/api/handovers");

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlerMapping;

    @Autowired
    MockMvc mockMvc;

    @Value("${jwt.secret}")
    String secret;

    @Value("${jwt.issuer}")
    String issuer;

    // 어떤 규칙에도 없는 역할 하나만 가진 토큰
    private String tokenWithUnknownRole() {
        return "Bearer " + JWT.create()
                .withSubject("1")
                .withClaim("loginId", "role-rule-tester")
                .withClaim("organizationId", 1L)
                .withArrayClaim("roles", new String[]{"ROLE_NO_RULE_ROLE"})
                .withIssuer(issuer)
                .withIssuedAt(Instant.now().minus(1, ChronoUnit.HOURS))
                .withExpiresAt(Instant.now().plus(1, ChronoUnit.HOURS))
                .sign(Algorithm.HMAC512(secret));
    }

    private boolean isForbidden(MvcResult result) throws Exception {
        return result.getResponse().getStatus() == 403
                && result.getResponse().getContentAsString().contains("\"FORBIDDEN\"");
    }

    @Test
    void 모든_변경_API는_역할_규칙이_있거나_예외_목록에_있다() throws Exception {
        String token = tokenWithUnknownRole();
        TreeSet<String> withoutRule = new TreeSet<>();
        TreeSet<String> staleExceptions = new TreeSet<>(EXCEPTIONS.keySet());
        int checked = 0;

        for (RequestMappingInfo info : handlerMapping.getHandlerMethods().keySet()) {
            if (info.getPathPatternsCondition() == null) {
                continue;
            }
            for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
                if (!pattern.startsWith("/api/")) {
                    continue;
                }
                for (RequestMethod method : info.getMethodsCondition().getMethods()) {
                    if (!MUTATING.contains(method)) {
                        continue;
                    }
                    String key = method.name() + " " + pattern;
                    staleExceptions.remove(key);
                    if (EXCEPTIONS.containsKey(key)
                            || OPEN_PREFIXES.stream().anyMatch(pattern::startsWith)) {
                        continue;
                    }
                    checked++;

                    String path = pattern.replaceAll("\\{[^}]+}", "1");
                    MvcResult result = mockMvc.perform(request(org.springframework.http.HttpMethod.valueOf(method.name()), path)
                                    .header(HttpHeaders.AUTHORIZATION, token)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{}"))
                            .andReturn();
                    if (!isForbidden(result)) {
                        withoutRule.add(key + " -> " + result.getResponse().getStatus());
                    }
                }
            }
        }

        assertThat(checked).as("검사한 변경 API가 없다").isPositive();
        assertThat(withoutRule)
                .as("역할 규칙이 없는 변경 API, SecurityConfig에 규칙을 추가하거나 EXCEPTIONS에 사유와 함께 넣는다")
                .isEmpty();
        assertThat(staleExceptions)
                .as("EXCEPTIONS에 있지만 실제로 없는 API, 목록에서 지운다")
                .isEmpty();
    }
}
