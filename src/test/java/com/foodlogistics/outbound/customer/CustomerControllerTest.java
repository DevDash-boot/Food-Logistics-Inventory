package com.foodlogistics.outbound.customer;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.organization.OrganizationStatus;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.common.audit.AuditLog;
import com.foodlogistics.common.audit.AuditLogRepository;
import com.foodlogistics.subscription.billing.SubscriptionAccessService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.anonymous;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 출고처 API의 상태 코드·응답 형식·조직 범위가 API 명세와 맞는지 확인한다. (#8, #14)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CustomerControllerTest {

    private static final String BASE = "/api/customers";

    // 이 테스트는 도메인 API 동작을 검증한다.
    // 구독 접근 정책은 별도 테스트에서 확인하므로 여기서는 구독 서비스를 mock 처리한다.
    @MockitoBean
    private SubscriptionAccessService subscriptionAccessService;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    OrganizationRepository organizationRepository;

    @Autowired
    CustomerRepository customerRepository;

    @Autowired
    UserRepository userRepository;

    @Autowired
    AuditLogRepository auditLogRepository;

    private Organization organization;

    @BeforeEach
    void login() {
        organization = saveOrganization("출고처 테스트 조직");
        TestSecurityContextHolder.setAuthentication(loginOf(organization));
    }

    private Organization saveOrganization(String name) {
        return organizationRepository.save(new Organization(null, OrganizationStatus.ACTIVE, name));
    }

    private Long savedUserId(Organization organization) {
        return userRepository.save(User.builder()
                .loginId("customer-" + UUID.randomUUID())
                .encodedPassword("test-hash")
                .name("출고처 테스트")
                .organization(organization)
                .build()).getId();
    }

    private Authentication loginOf(Organization organization) {
        JwtPrincipal principal = new JwtPrincipal(savedUserId(organization), organization.getId(), "customer-tester", List.of(new SimpleGrantedAuthority("ROLE_OUTBOUND_STAFF")));
        return new UsernamePasswordAuthenticationToken(principal, null, principal.authorities());
    }

    private ResultActions createCustomer(String code, String name, String address) throws Exception {
        String addressJson = address == null ? "null" : "\"" + address + "\"";
        return mockMvc.perform(post(BASE)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        { "code": "%s", "name": "%s", "address": %s }
                        """.formatted(code, name, addressJson)));
    }

    // ---------- 감사 로그 ----------

    @Test
    void 등록_수정_중지_재사용은_감사_로그를_남긴다() throws Exception {
        createCustomer("C001", "가나마트", "서울").andExpect(status().isCreated());
        Long id = customerRepository.findAll().stream()
                .filter(customer -> customer.getOrganization().getId().equals(organization.getId()))
                .findFirst().orElseThrow().getId();

        mockMvc.perform(patch(BASE + "/{id}", id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"다라마트\",\"address\":\"부산\"}")).andExpect(status().isOk());
        mockMvc.perform(post(BASE + "/{id}/deactivate", id)).andExpect(status().isOk());
        mockMvc.perform(post(BASE + "/{id}/deactivate", id)).andExpect(status().isConflict());
        mockMvc.perform(post(BASE + "/{id}/activate", id)).andExpect(status().isOk());

        List<AuditLog> logs = auditLogs();
        assertThat(logs).extracting(AuditLog::getAction).containsExactlyInAnyOrder(
                "CUSTOMER_CREATED", "CUSTOMER_UPDATED", "CUSTOMER_DEACTIVATED", "CUSTOMER_ACTIVATED");
        assertThat(logs).allMatch(log -> log.getTargetType().equals("Customer") && log.getTargetId().equals(id));
        assertThat(logs).extracting(AuditLog::getChangeSummary)
                .contains("출고처 수정 전: 가나마트 / 서울, 수정 후: 다라마트 / 부산");
    }

    @Test
    void 이름과_주소가_최대_길이여도_감사_로그_때문에_실패하지_않는다() throws Exception {
        createCustomer("C001", "이".repeat(100), "주".repeat(255)).andExpect(status().isCreated());

        assertThat(auditLogs()).singleElement()
                .satisfies(log -> assertThat(log.getChangeSummary()).hasSize(255).endsWith("..."));
    }

    private List<AuditLog> auditLogs() {
        return auditLogRepository.searchByOrganization(organization.getId(), Pageable.unpaged()).getContent();
    }

    // ---------- 등록 ----------

    @Test
    void 코드와_이름과_주소의_앞뒤_공백을_지우고_저장한다() throws Exception {
        createCustomer(" C001 ", " 가나마트 ", " 서울 ")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.code").value("C001"))
                .andExpect(jsonPath("$.data.name").value("가나마트"))
                .andExpect(jsonPath("$.data.address").value("서울"));

        createCustomer("C001 ", "다른 이름", null).andExpect(status().isConflict());
    }

    @Test
    void 등록하면_201과_공통_성공_형식으로_응답한다() throws Exception {
        createCustomer("C001", "가나마트", "서울시 중구")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.id").isNumber())
                .andExpect(jsonPath("$.data.code").value("C001"))
                .andExpect(jsonPath("$.data.name").value("가나마트"))
                .andExpect(jsonPath("$.data.address").value("서울시 중구"))
                .andExpect(jsonPath("$.data.active").value(true))
                .andExpect(jsonPath("$.message").value("성공"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void 주소는_선택이라_없어도_등록된다() throws Exception {
        createCustomer("C002", "다라마트", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.address").doesNotExist());
    }

    @Test
    void 같은_조직에서_코드가_겹치면_409_CONFLICT() throws Exception {
        createCustomer("C001", "가나마트", null).andExpect(status().isCreated());

        createCustomer("C001", "다른마트", null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    @Test
    void 다른_조직에서는_같은_코드를_쓸_수_있다() throws Exception {
        createCustomer("C001", "가나마트", null).andExpect(status().isCreated());
        TestSecurityContextHolder.setAuthentication(loginOf(saveOrganization("다른 조직")));

        createCustomer("C001", "가나마트", null).andExpect(status().isCreated());
    }

    @Test
    void 코드와_이름이_비어_있으면_400_VALIDATION_FAILED와_필드_오류를_준다() throws Exception {
        mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "code": "", "name": " " }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("code")))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("name")));
    }

    @Test
    void 코드_50자는_통과하고_51자는_400이다() throws Exception {
        createCustomer("c".repeat(50), "경계값마트", null).andExpect(status().isCreated());

        createCustomer("c".repeat(51), "경계값마트", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("code")));
    }

    @Test
    void 이름_100자는_통과하고_101자는_400이다() throws Exception {
        createCustomer("C100", "이".repeat(100), null).andExpect(status().isCreated());

        createCustomer("C101", "이".repeat(101), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field").value(hasItem("name")));
    }

    // ---------- 검색·목록 ----------

    @Test
    void 이름이나_코드_일부로_검색하고_공통_페이징_형식으로_응답한다() throws Exception {
        createCustomer("C001", "가나마트", null).andExpect(status().isCreated());
        createCustomer("D002", "다라슈퍼", null).andExpect(status().isCreated());

        mockMvc.perform(get(BASE).param("keyword", "가나"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[*].code").value(contains("C001")))
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.totalPages").value(1));

        mockMvc.perform(get(BASE).param("keyword", "D00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[*].name").value(contains("다라슈퍼")));
    }

    @Test
    void active로_사용_여부를_걸러낸다() throws Exception {
        createCustomer("C001", "가나마트", null).andExpect(status().isCreated());

        mockMvc.perform(get(BASE).param("active", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1));
        mockMvc.perform(get(BASE).param("active", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void 목록은_같은_조직의_출고처만_보여_준다() throws Exception {
        createCustomer("C001", "우리조직마트", null).andExpect(status().isCreated());
        Organization other = saveOrganization("다른 조직");
        customerRepository.save(Customer.create(other, "X001", "남의마트", null));

        mockMvc.perform(get(BASE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[*].name").value(contains("우리조직마트")));
    }

    @Test
    void active가_true_false가_아니면_400이다() throws Exception {
        mockMvc.perform(get(BASE).param("active", "maybe"))
                .andExpect(status().isBadRequest());
    }

    // ---------- 인증 ----------

    @Test
    void 로그인하지_않으면_401_UNAUTHORIZED() throws Exception {
        mockMvc.perform(get(BASE).with(anonymous()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        mockMvc.perform(post(BASE).with(anonymous())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void 인증된_다른_사용자도_조직이_다르면_서로의_출고처를_볼_수_없다() throws Exception {
        createCustomer("C001", "가나마트", null).andExpect(status().isCreated());

        mockMvc.perform(get(BASE).with(authentication(loginOf(saveOrganization("남의 조직")))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    // ---------- 수정·사용 중지 ----------

    private Long savedCustomerId(String code) {
        return customerRepository.save(Customer.create(organization, code, "기존 출고처", "서울")).getId();
    }

    private ResultActions patchCustomer(Long id, String json) throws Exception {
        return mockMvc.perform(patch(BASE + "/{id}", id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    @Test
    void 이름과_주소를_수정하면_200이고_코드와_사용_여부는_그대로다() throws Exception {
        Long id = savedCustomerId("C001");

        patchCustomer(id, "{ \"name\": \"새 출고처\", \"address\": \"부산\" }")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id))
                .andExpect(jsonPath("$.data.code").value("C001"))
                .andExpect(jsonPath("$.data.name").value("새 출고처"))
                .andExpect(jsonPath("$.data.address").value("부산"))
                .andExpect(jsonPath("$.data.active").value(true));
        Customer saved = customerRepository.findById(id).orElseThrow();
        org.assertj.core.api.Assertions.assertThat(saved.getName()).isEqualTo("새 출고처");
    }

    @Test
    void 수정할_때_이름이_비어_있거나_길면_400_VALIDATION_FAILED() throws Exception {
        Long id = savedCustomerId("C001");

        patchCustomer(id, "{ \"name\": \"\" }")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        patchCustomer(id, "{ \"name\": \"" + "가".repeat(101) + "\" }")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 없는_출고처와_다른_조직의_출고처는_404_NOT_FOUND() throws Exception {
        Long id = savedCustomerId("C001");
        TestSecurityContextHolder.setAuthentication(loginOf(saveOrganization("남의 조직")));

        patchCustomer(999_999L, "{ \"name\": \"새 출고처\" }")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        patchCustomer(id, "{ \"name\": \"새 출고처\" }").andExpect(status().isNotFound());
        mockMvc.perform(post(BASE + "/{id}/deactivate", id)).andExpect(status().isNotFound());
        mockMvc.perform(post(BASE + "/{id}/activate", id)).andExpect(status().isNotFound());
        org.assertj.core.api.Assertions.assertThat(customerRepository.findById(id).orElseThrow().isActive()).isTrue();
    }

    @Test
    void 사용_중지하면_active가_false가_되고_다시_사용할_수_있다() throws Exception {
        Long id = savedCustomerId("C001");

        mockMvc.perform(post(BASE + "/{id}/deactivate", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));
        mockMvc.perform(get(BASE).param("active", "false"))
                .andExpect(jsonPath("$.data.totalElements").value(1));

        mockMvc.perform(post(BASE + "/{id}/activate", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(true));
    }

    @Test
    void 이미_같은_상태면_409_INVALID_STATE() throws Exception {
        Long id = savedCustomerId("C001");

        mockMvc.perform(post(BASE + "/{id}/activate", id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
        mockMvc.perform(post(BASE + "/{id}/deactivate", id)).andExpect(status().isOk());
        mockMvc.perform(post(BASE + "/{id}/deactivate", id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
    }

    @Test
    void 사용_중지한_출고처도_이름을_수정할_수_있다() throws Exception {
        Long id = savedCustomerId("C001");
        mockMvc.perform(post(BASE + "/{id}/deactivate", id)).andExpect(status().isOk());

        patchCustomer(id, "{ \"name\": \"새 출고처\" }")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));
    }

    // ---------- 권한 ----------

    private void loginAs(String authority) {
        JwtPrincipal principal = new JwtPrincipal(savedUserId(organization), organization.getId(), "role-tester",
                List.of(new SimpleGrantedAuthority(authority)));
        TestSecurityContextHolder.setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.authorities()));
    }

    @Test
    void 조직_관리자는_출고처를_등록할_수_있다() throws Exception {
        loginAs("ROLE_ORG_ADMIN");

        createCustomer("C001", "가나마트", null).andExpect(status().isCreated());
    }

    @Test
    void 다른_담당_역할은_출고처_등록이_403_FORBIDDEN() throws Exception {
        loginAs("ROLE_INBOUND_STAFF");

        createCustomer("C001", "가나마트", null)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void 조직_관리자는_출고처를_수정하고_사용_중지할_수_있다() throws Exception {
        Long id = savedCustomerId("C001");
        loginAs("ROLE_ORG_ADMIN");

        patchCustomer(id, "{ \"name\": \"새 출고처\" }").andExpect(status().isOk());
        mockMvc.perform(post(BASE + "/{id}/deactivate", id)).andExpect(status().isOk());
        mockMvc.perform(post(BASE + "/{id}/activate", id)).andExpect(status().isOk());
    }

    @Test
    void 다른_담당_역할은_출고처_수정과_사용_중지가_403_FORBIDDEN() throws Exception {
        Long id = savedCustomerId("C001");
        loginAs("ROLE_INBOUND_STAFF");

        patchCustomer(id, "{ \"name\": \"새 출고처\" }")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mockMvc.perform(post(BASE + "/{id}/deactivate", id)).andExpect(status().isForbidden());
        mockMvc.perform(post(BASE + "/{id}/activate", id)).andExpect(status().isForbidden());
        org.assertj.core.api.Assertions.assertThat(customerRepository.findById(id).orElseThrow().getName())
                .isEqualTo("기존 출고처");
    }

    @Test
    void 로그인하지_않으면_출고처_수정이_401() throws Exception {
        Long id = savedCustomerId("C001");
        TestSecurityContextHolder.clearContext();

        patchCustomer(id, "{ \"name\": \"새 출고처\" }").andExpect(status().isUnauthorized());
    }
}
