package com.foodlogistics.subscription.billing;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.common.audit.AuditLog;
import com.foodlogistics.common.audit.AuditLogRepository;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.subscription.plan.SubscriptionPlan;
import com.foodlogistics.subscription.plan.SubscriptionPlanRepository;
import com.foodlogistics.subscription.portone.PortOnePaymentGateway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;

@SpringBootTest(properties = {
        "JWT_SECRET=0123456789012345678901234567890123456789012345678901234567890123"
})
@Transactional
class SubscriptionServiceTest {

    @Autowired
    private SubscriptionService subscriptionService;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private SubscriptionPlanRepository subscriptionPlanRepository;

    @Autowired
    private SubscriptionRepository subscriptionRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @MockitoBean
    private PortOnePaymentGateway portOnePaymentGateway;

    @Test
    void failedFirstPaymentRecordsPaymentFailureAuditLog() {
        String suffix = UUID.randomUUID().toString();
        BigDecimal amount = new BigDecimal("200000");
        String billingKey = "billing-" + suffix;

        Organization organization = organizationRepository.save(
                new Organization("subscription-test-" + suffix)
        );
        User user = userRepository.save(new User(
                null,
                "subscription-user-" + suffix,
                "test-password",
                "구독 테스트 사용자",
                organization,
                UserStatus.ACTIVE
        ));
        SubscriptionPlan plan = subscriptionPlanRepository.save(
                SubscriptionPlan.create(
                        "SUB-" + suffix,
                        "구독 테스트 플랜",
                        amount,
                        "KRW"
                )
        );

        given(portOnePaymentGateway.getBillingKeyDetails(billingKey))
                .willReturn(new PortOnePaymentGateway.BillingKeyDetails("카드"));

        given(portOnePaymentGateway.getPayment(anyString()))
                .willAnswer(invocation -> {
                    String paymentId = invocation.getArgument(0);
                    return new PortOnePaymentGateway.PaymentDetails(
                            paymentId,
                            "FAILED",
                            amount,
                            null
                    );
                });

        assertThatThrownBy(() -> subscriptionService.subscribe(
                organization.getId(),
                user.getId(),
                new SubscriptionReq(plan.getId(), billingKey)
        )).isInstanceOf(ApiException.class);

        Subscription subscription = subscriptionRepository
                .findFirstByOrganization_IdOrderByIdDesc(organization.getId())
                .orElseThrow();

        Payment payment = paymentRepository
                .findFirstBySubscription_IdOrderByIdDesc(subscription.getId())
                .orElseThrow();

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(subscription.getStatus()).isEqualTo(SubscriptionStatus.PENDING);

        var logs = auditLogRepository
                .searchByOrganization(organization.getId(), PageRequest.of(0, 20))
                .getContent();

        assertThat(logs)
                .extracting(AuditLog::getAction)
                .containsExactly("PAYMENT_FAILED");
    }
    @Test
    void successfulFirstPaymentRecordsPaymentAndSubscriptionAuditLogs() {
        String suffix = UUID.randomUUID().toString();
        BigDecimal amount = new BigDecimal("200000");
        String billingKey = "billing-success-" + suffix;
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now();

        Organization organization = organizationRepository.save(
                new Organization("subscription-success-test-" + suffix)
        );
        User user = userRepository.save(new User(
                null,
                "subscription-success-user-" + suffix,
                "test-password",
                "구독 성공 테스트 사용자",
                organization,
                UserStatus.ACTIVE
        ));
        SubscriptionPlan plan = subscriptionPlanRepository.save(
                SubscriptionPlan.create(
                        "SUB-SUCCESS-" + suffix,
                        "구독 성공 테스트 플랜",
                        amount,
                        "KRW"
                )
        );

        given(portOnePaymentGateway.getBillingKeyDetails(billingKey))
                .willReturn(new PortOnePaymentGateway.BillingKeyDetails("카드"));

        given(portOnePaymentGateway.getPayment(anyString()))
                .willAnswer(invocation -> {
                    String paymentId = invocation.getArgument(0);
                    return new PortOnePaymentGateway.PaymentDetails(
                            paymentId,
                            "PAID",
                            amount,
                            paidAt
                    );
                });

        SubscriptionRes result = subscriptionService.subscribe(
                organization.getId(),
                user.getId(),
                new SubscriptionReq(plan.getId(), billingKey)
        );

        assertThat(result.status()).isEqualTo(SubscriptionStatus.ACTIVE);

        var logs = auditLogRepository
                .searchByOrganization(organization.getId(), PageRequest.of(0, 20))
                .getContent();

        assertThat(logs)
                .extracting(AuditLog::getAction)
                .containsExactlyInAnyOrder("PAYMENT_PAID", "SUBSCRIPTION_ACTIVATED");
    }
}