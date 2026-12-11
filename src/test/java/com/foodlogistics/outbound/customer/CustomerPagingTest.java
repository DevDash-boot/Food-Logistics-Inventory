package com.foodlogistics.outbound.customer;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 출고처 목록 API의 페이징 검증(#14)과 허용 정렬 필드(name, code, id)를 확인한다.
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CustomerPagingTest {

    private static final String BASE = "/api/customers";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    OrganizationRepository organizationRepository;

    @BeforeEach
    void login() {
        Organization organization = organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, "출고처 페이징 조직"));
        JwtPrincipal principal = new JwtPrincipal(1L, organization.getId(), "customer-tester", List.of());
        Authentication authentication = new UsernamePasswordAuthenticationToken(principal, null, principal.authorities());
        TestSecurityContextHolder.setAuthentication(authentication);
    }

    @Test
    void 허용된_sort_필드로_조회된다() throws Exception {
        for (String sort : List.of("name,asc", "code,desc", "id")) {
            mockMvc.perform(get(BASE).param("sort", sort))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void 출고처에_없는_requestedDate_정렬은_500이_아니라_400이다() throws Exception {
        mockMvc.perform(get(BASE).param("sort", "requestedDate,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void size가_101이면_400이다() throws Exception {
        mockMvc.perform(get(BASE).param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }
}
