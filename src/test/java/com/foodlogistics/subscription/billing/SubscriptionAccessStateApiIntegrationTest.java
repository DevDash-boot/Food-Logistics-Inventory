package com.foodlogistics.subscription.billing;

import com.foodlogistics.account.auth.JwtPrincipal;
import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.subscription.plan.SubscriptionPlan;
import com.foodlogistics.subscription.plan.SubscriptionPlanRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "JWT_SECRET=0123456789012345678901234567890123456789012345678901234567890123"
})
@AutoConfigureMockMvc
@Transactional
class SubscriptionAccessStateApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private SubscriptionPlanRepository subscriptionPlanRepository;

    @Autowired
    private BillingKeyRepository billingKeyRepository;

    @Autowired
    private SubscriptionRepository subscriptionRepository;

    @Test
    void mutationsAreBlockedWhenOrganizationHasNoSubscription() throws Exception {
        Organization organization = createOrganization();

        // 네 도메인의 대표 변경 API가 실제 접근 서비스에서 차단되는지 확인한다.
        assertMutationBlocked(organization.getId(), "INBOUND_STAFF", "/api/inbound-orders");
        assertMutationBlocked(organization.getId(), "INVENTORY_STAFF", "/api/product-categories");
        assertMutationBlocked(organization.getId(), "OUTBOUND_STAFF", "/api/outbound-orders");
        assertMutationBlocked(organization.getId(), "QUALITY_STAFF", "/api/returns");
    }

    @Test
    void mutationsAreBlockedWhenSubscriptionIsCancelled() throws Exception {
        Organization organization = createOrganization();
        createSubscription(organization, SubscriptionStatus.CANCELLED);

        assertMutationBlocked(organization.getId(), "INBOUND_STAFF", "/api/inbound-orders");
        assertMutationBlocked(organization.getId(), "INVENTORY_STAFF", "/api/product-categories");
        assertMutationBlocked(organization.getId(), "OUTBOUND_STAFF", "/api/outbound-orders");
        assertMutationBlocked(organization.getId(), "QUALITY_STAFF", "/api/returns");
    }

    @Test
    void inventoryMutationsAreBlockedWithoutSubscription() throws Exception {
        Organization organization = createOrganization();
        Long organizationId = organization.getId();

        // 재고 이동 요청 차단
        assertMutationBlocked(
                organizationId, "INVENTORY_STAFF", "/api/inventory/movements"
        );

        // 재고 조정 요청 차단
        assertMutationBlocked(
                organizationId, "ORG_ADMIN", "/api/inventory/adjustments"
        );

        // 재고 실사 요청 차단
        assertMutationBlocked(
                organizationId, "INVENTORY_STAFF", "/api/stocktakes"
        );

        // 재고 폐기 요청 차단
        assertMutationBlocked(
                organizationId, "INVENTORY_STAFF",
                "/api/inventory/disposal-requests"
        );
    }

    @Test
    void getRequestsAreAllowedWithoutSubscription() throws Exception {
        Organization organization = createOrganization();
        Long organizationId = organization.getId();

        // 조회 API는 구독이 없어도 실제 각 도메인 컨트롤러까지 도달해야 한다.
        mockMvc.perform(get("/api/inbound-orders")
                        .with(authentication(authenticationWithRole(organizationId, "INBOUND_STAFF"))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/product-categories")
                        .param("categoryGroup", "UNCATEGORIZED")
                        .with(authentication(authenticationWithRole(organizationId, "INVENTORY_STAFF"))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/outbound-orders")
                        .with(authentication(authenticationWithRole(organizationId, "OUTBOUND_STAFF"))))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/returns")
                        .with(authentication(authenticationWithRole(organizationId, "QUALITY_STAFF"))))
                .andExpect(status().isOk());
    }

    @Test
    void pastDueSubscriptionAllowsMutationDuringGracePeriod() throws Exception {
        Organization organization = createOrganization();

        // 기간 종료가 하루 지난 구독은 3일 유예 기간 안에 있다.
        createPastDueSubscription(organization, LocalDateTime.now().minusMonths(1).minusDays(1));

        // 구독 검사를 통과한 뒤 빈 요청 본문의 검증에서 400이 나와야 한다.
        // 구독 때문에 차단됐다면 403 SUBSCRIPTION_REQUIRED가 반환된다.
        mockMvc.perform(post("/api/inbound-orders")
                        .with(authentication(authenticationWithRole(
                                organization.getId(), "INBOUND_STAFF")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void pastDueSubscriptionIsBlockedAfterGracePeriod() throws Exception {
        Organization organization = createOrganization();

        // 기간 종료가 4일 지난 구독은 3일 유예 기간을 넘었다.
        createPastDueSubscription(organization, LocalDateTime.now().minusMonths(1).minusDays(4));

        mockMvc.perform(post("/api/inbound-orders")
                        .with(authentication(authenticationWithRole(
                                organization.getId(), "INBOUND_STAFF")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(ErrorCode.SUBSCRIPTION_REQUIRED.name()));
    }

    private void assertMutationBlocked(
            Long organizationId,
            String role,
            String path
    ) throws Exception {
        mockMvc.perform(post(path)
                        .with(authentication(authenticationWithRole(organizationId, role)))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(ErrorCode.SUBSCRIPTION_REQUIRED.name()));
    }

    private Organization createOrganization() {
        String suffix = UUID.randomUUID().toString();
        return organizationRepository.save(new Organization("구독 접근 테스트 조직-" + suffix));
    }

    private void createSubscription(Organization organization, SubscriptionStatus status) {
        LocalDateTime paidAt = LocalDateTime.now().minusDays(2);

        Subscription subscription = Subscription.create(
                organization,
                subscriptionPlanRepository.save(SubscriptionPlan.create(
                        "ACCESS-" + UUID.randomUUID(),
                        "접근 테스트 플랜",
                        new BigDecimal("200000"),
                        "KRW"
                )),
                billingKeyRepository.save(BillingKey.create(
                        organization,
                        "access-test-" + UUID.randomUUID(),
                        "테스트 결제수단"
                ))
        );
        subscription.activate(paidAt);

        if (status == SubscriptionStatus.CANCELLED) {
            subscription.cancelByRefund();
        }

        subscriptionRepository.saveAndFlush(subscription);
    }

    private void createPastDueSubscription(Organization organization, LocalDateTime paidAt) {
        Subscription subscription = Subscription.create(
                organization,
                subscriptionPlanRepository.save(SubscriptionPlan.create(
                        "PAST-DUE-" + UUID.randomUUID(),
                        "유예 기간 테스트 플랜",
                        new BigDecimal("200000"),
                        "KRW"
                )),
                billingKeyRepository.save(BillingKey.create(
                        organization,
                        "past-due-test-" + UUID.randomUUID(),
                        "테스트 결제수단"
                ))
        );
        subscription.activate(paidAt);
        subscription.markPastDue(LocalDateTime.now());

        subscriptionRepository.saveAndFlush(subscription);
    }

    private UsernamePasswordAuthenticationToken authenticationWithRole(
            Long organizationId,
            String role
    ) {
        JwtPrincipal principal = new JwtPrincipal(
                1L,
                organizationId,
                "subscription-state-tester",
                List.of(new SimpleGrantedAuthority("ROLE_" + role))
        );

        return new UsernamePasswordAuthenticationToken(
                principal,
                null,
                principal.authorities()
        );
    }
}