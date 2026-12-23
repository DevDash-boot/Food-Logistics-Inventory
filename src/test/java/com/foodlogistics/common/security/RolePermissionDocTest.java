package com.foodlogistics.common.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

// API 명세의 역할별 권한 표가 SecurityConfig 규칙과 같은지 확인한다. (#14 14-1 ②)
// 표의 각 행을 역할 5개로 호출해 허용되지 않은 역할만 403 FORBIDDEN인지 본다.
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class RolePermissionDocTest {

    private static final Path API_SPEC = Path.of("docs", "설계", "API-명세.md");
    private static final List<String> ALL_ROLES =
            List.of("ORG_ADMIN", "INBOUND_STAFF", "INVENTORY_STAFF", "OUTBOUND_STAFF", "QUALITY_STAFF");
    private static final Pattern BACKTICK = Pattern.compile("`([^`]+)`");

    @Autowired
    MockMvc mockMvc;

    @Value("${jwt.secret}")
    String secret;

    @Value("${jwt.issuer}")
    String issuer;

    // 표의 한 행, 허용 역할이 비어 있으면 로그인 사용자 전체
    private record Row(List<String> methods, List<String> paths, Set<String> allowedRoles) {
    }

    private String token(String role) {
        return "Bearer " + JWT.create()
                .withSubject("1")
                .withClaim("loginId", "permission-doc-tester")
                .withClaim("organizationId", 1L)
                .withArrayClaim("roles", new String[]{"ROLE_" + role})
                .withIssuer(issuer)
                .withIssuedAt(Instant.now().minus(1, ChronoUnit.HOURS))
                .withExpiresAt(Instant.now().plus(1, ChronoUnit.HOURS))
                .sign(Algorithm.HMAC512(secret));
    }

    // 역할별 권한 표 구간의 행만 읽는다.
    private List<Row> readRows() throws IOException {
        List<Row> rows = new ArrayList<>();
        boolean inSection = false;
        for (String line : Files.readAllLines(API_SPEC)) {
            if (line.startsWith("#### 역할별 권한")) {
                inSection = true;
                continue;
            }
            if (inSection && line.startsWith("#")) {
                break;
            }
            if (!inSection || !line.startsWith("|")) {
                continue;
            }
            String[] cells = line.split("\\|");
            if (cells.length < 4) {
                continue;
            }
            List<String> methods = new ArrayList<>();
            for (String m : cells[1].split("[·,]")) {
                String name = m.trim();
                if (name.matches("GET|POST|PUT|PATCH|DELETE")) {
                    methods.add(name);
                }
            }
            if (methods.isEmpty()) {
                continue;
            }
            List<String> paths = new ArrayList<>();
            Matcher pm = BACKTICK.matcher(cells[2]);
            while (pm.find()) {
                paths.add(pm.group(1));
            }
            // 로그인 사용자 전체 허용 행은 역할을 비워 둔다, 작성자 검사는 Service
            Set<String> roles = new LinkedHashSet<>();
            Matcher rm = BACKTICK.matcher(cells[3]);
            while (rm.find() && !cells[3].contains("로그인 사용자")) {
                roles.add(rm.group(1));
            }
            rows.add(new Row(methods, paths, roles));
        }
        return rows;
    }

    // 명세 경로를 호출 가능한 경로로 바꾼다.
    private String concretePath(String docPath) {
        return docPath.replaceAll("\\{[^}]+}", "1").replace("/**", "/1");
    }

    private boolean isForbidden(MvcResult result) throws Exception {
        return result.getResponse().getStatus() == 403
                && result.getResponse().getContentAsString().contains("\"FORBIDDEN\"");
    }

    @Test
    void 명세의_역할별_권한_표가_SecurityConfig_규칙과_같다() throws Exception {
        List<Row> rows = readRows();
        assertThat(rows).as("역할별 권한 표를 읽지 못했다").isNotEmpty();

        TreeSet<String> mismatches = new TreeSet<>();
        for (Row row : rows) {
            for (String method : row.methods()) {
                for (String docPath : row.paths()) {
                    String path = concretePath(docPath);
                    for (String role : ALL_ROLES) {
                        boolean shouldBeAllowed = row.allowedRoles().isEmpty() || row.allowedRoles().contains(role);
                        MvcResult result = mockMvc.perform(request(HttpMethod.valueOf(method), path)
                                        .header(HttpHeaders.AUTHORIZATION, token(role))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{}"))
                                .andReturn();
                        boolean forbidden = isForbidden(result);
                        if (shouldBeAllowed == forbidden) {
                            mismatches.add(method + " " + docPath + " " + role
                                    + (shouldBeAllowed ? " 명세는 허용, 실제는 403" : " 명세는 거부, 실제는 허용")
                                    + " (" + result.getResponse().getStatus() + ")");
                        }
                    }
                }
            }
        }

        assertThat(mismatches).as("명세 권한표와 SecurityConfig가 다른 항목").isEmpty();
    }
}
