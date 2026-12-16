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
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.http.HttpHeaders;

import java.math.BigDecimal;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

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

    @Autowired
    private BillingKeyRepository billingKeyRepository;

    @Test
    void retryRequestRateLimitKeepsPaymentReady() {
        RecoveryFixture fixture = createRecoveryFixture("retry-rate-limit");

        given(portOnePaymentGateway.getPayment(fixture.paymentId()))
                .willThrow(notFoundException())
                .willThrow(notFoundException());

        doThrow(new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS, "rate limited"))
                .when(portOnePaymentGateway)
                .requestBillingPayment(
                        anyString(), anyString(), anyString(), anyString(),
                        anyString(), any(BigDecimal.class), anyString()
                );

        assertThatThrownBy(() -> subscriptionService.subscribe(
                fixture.organization().getId(),
                fixture.user().getId(),
                new SubscriptionReq(fixture.plan().getId(), fixture.billingKey())
        ))
                .isInstanceOf(HttpClientErrorException.class)
                .satisfies(error ->
                        assertThat(((HttpClientErrorException) error).getStatusCode())
                                .isEqualTo(HttpStatus.TOO_MANY_REQUESTS));

        assertThat(paymentRepository.findById(fixture.payment().getId()).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.READY);

        assertThat(paymentRepository.findFirstBySubscription_IdOrderByIdDesc(fixture.subscription().getId())
                .orElseThrow().getPaymentId())
                .isEqualTo(fixture.paymentId());
    }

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
    @Test
    void retryWithPaidReadyPaymentActivatesSubscriptionWithoutNewCharge() {
        RecoveryFixture fixture = createRecoveryFixture("retry-paid");
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now();

        given(portOnePaymentGateway.getPayment(fixture.paymentId()))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(
                        fixture.paymentId(),
                        "PAID",
                        fixture.amount(),
                        paidAt
                ));

        SubscriptionRes result = subscriptionService.subscribe(
                fixture.organization().getId(),
                fixture.user().getId(),
                new SubscriptionReq(fixture.plan().getId(), fixture.billingKey())
        );

        assertThat(result.status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(paymentRepository.findById(fixture.payment().getId()).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.PAID);

        verify(portOnePaymentGateway, never()).requestBillingPayment(
                anyString(), anyString(), anyString(), anyString(),
                anyString(), any(BigDecimal.class), anyString()
        );

        var logs = auditLogRepository
                .searchByOrganization(fixture.organization().getId(), PageRequest.of(0, 20))
                .getContent();

        assertThat(logs)
                .extracting(AuditLog::getAction)
                .containsExactlyInAnyOrder("PAYMENT_PAID", "SUBSCRIPTION_ACTIVATED");
    }

    @Test
    void retryWithFailedReadyPaymentMarksOldPaymentFailedAndCreatesNewPayment() {
        RecoveryFixture fixture = createRecoveryFixture("retry-failed");
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now();

        given(portOnePaymentGateway.getBillingKeyDetails(fixture.billingKey()))
                .willReturn(new PortOnePaymentGateway.BillingKeyDetails("카드"));

        given(portOnePaymentGateway.getPayment(anyString()))
                .willAnswer(invocation -> {
                    String paymentId = invocation.getArgument(0);

                    if (fixture.paymentId().equals(paymentId)) {
                        return new PortOnePaymentGateway.PaymentDetails(
                                paymentId, "FAILED", fixture.amount(), null
                        );
                    }

                    return new PortOnePaymentGateway.PaymentDetails(
                            paymentId, "PAID", fixture.amount(), paidAt
                    );
                });

        SubscriptionRes result = subscriptionService.subscribe(
                fixture.organization().getId(),
                fixture.user().getId(),
                new SubscriptionReq(fixture.plan().getId(), fixture.billingKey())
        );

        assertThat(result.status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(paymentRepository.findById(fixture.payment().getId()).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.FAILED);

        Payment latestPayment = paymentRepository
                .findFirstBySubscription_IdOrderByIdDesc(fixture.subscription().getId())
                .orElseThrow();

        assertThat(latestPayment.getId()).isNotEqualTo(fixture.payment().getId());
        assertThat(latestPayment.getStatus()).isEqualTo(PaymentStatus.PAID);

        verify(portOnePaymentGateway).requestBillingPayment(
                anyString(), anyString(), anyString(), anyString(),
                anyString(), any(BigDecimal.class), anyString()
        );

        var logs = auditLogRepository
                .searchByOrganization(fixture.organization().getId(), PageRequest.of(0, 20))
                .getContent();

        assertThat(logs)
                .extracting(AuditLog::getAction)
                .containsExactlyInAnyOrder(
                        "PAYMENT_FAILED",
                        "PAYMENT_PAID",
                        "SUBSCRIPTION_ACTIVATED"
                );
    }

    @Test
    void retryWithProcessingPaymentDoesNotCreateAnotherPayment() {
        RecoveryFixture fixture = createRecoveryFixture("retry-processing");

        given(portOnePaymentGateway.getPayment(fixture.paymentId()))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(
                        fixture.paymentId(),
                        "READY",
                        fixture.amount(),
                        null
                ));

        assertThatThrownBy(() -> subscriptionService.subscribe(
                fixture.organization().getId(),
                fixture.user().getId(),
                new SubscriptionReq(fixture.plan().getId(), fixture.billingKey())
        )).isInstanceOf(ApiException.class);

        assertThat(paymentRepository.findById(fixture.payment().getId()).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.READY);

        verify(portOnePaymentGateway, never()).requestBillingPayment(
                anyString(), anyString(), anyString(), anyString(),
                anyString(), any(BigDecimal.class), anyString()
        );
    }

    @Test
    void retryWithMissingPortOnePaymentResendsUsingTheSamePaymentId() {
        RecoveryFixture fixture = createRecoveryFixture("retry-not-found");
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now();

        given(portOnePaymentGateway.getPayment(fixture.paymentId()))
                .willThrow(notFoundException())
                .willReturn(new PortOnePaymentGateway.PaymentDetails(
                        fixture.paymentId(), "PAID", fixture.amount(), paidAt
                ));

        SubscriptionRes result = subscriptionService.subscribe(
                fixture.organization().getId(),
                fixture.user().getId(),
                new SubscriptionReq(fixture.plan().getId(), fixture.billingKey())
        );

        assertThat(result.status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(paymentRepository.findFirstBySubscription_IdOrderByIdDesc(fixture.subscription().getId())
                .orElseThrow().getPaymentId()).isEqualTo(fixture.paymentId());

        verify(portOnePaymentGateway).requestBillingPayment(
                fixture.billingKey(),
                fixture.paymentId(),
                "WMS 구독 - " + fixture.plan().getName(),
                fixture.user().getId().toString(),
                fixture.user().getName(),
                fixture.amount(),
                fixture.plan().getCurrency()
        );
        verify(portOnePaymentGateway, times(2)).getPayment(fixture.paymentId());
    }

    private HttpClientErrorException notFoundException() {
        return HttpClientErrorException.create(
                HttpStatus.NOT_FOUND,
                "payment not found",
                HttpHeaders.EMPTY,
                new byte[0],
                StandardCharsets.UTF_8
        );
    }

    private RecoveryFixture createRecoveryFixture(String prefix) {
        String suffix = prefix + "-" + UUID.randomUUID();
        BigDecimal amount = new BigDecimal("200000");
        String billingKeyValue = "billing-" + suffix;

        Organization organization = organizationRepository.save(
                new Organization("organization-" + suffix)
        );
        User user = userRepository.save(new User(
                null,
                "user-" + suffix,
                "test-password",
                "재시도 테스트 사용자",
                organization,
                UserStatus.ACTIVE
        ));
        SubscriptionPlan plan = subscriptionPlanRepository.save(
                SubscriptionPlan.create(
                        "PLAN-" + UUID.randomUUID(),
                        "재시도 테스트 플랜",
                        amount,
                        "KRW"
                )
        );
        BillingKey billingKey = billingKeyRepository.save(
                BillingKey.create(organization, billingKeyValue, "카드")
        );
        Subscription subscription = subscriptionRepository.save(
                Subscription.create(organization, plan, billingKey)
        );
        Payment payment = paymentRepository.save(
                Payment.create(subscription, user, "payment-" + suffix, amount)
        );

        return new RecoveryFixture(
                organization,
                user,
                plan,
                billingKeyValue,
                subscription,
                payment,
                payment.getPaymentId(),
                amount
        );
    }

    private record RecoveryFixture(
            Organization organization,
            User user,
            SubscriptionPlan plan,
            String billingKey,
            Subscription subscription,
            Payment payment,
            String paymentId,
            BigDecimal amount
    ) {
    }

}
