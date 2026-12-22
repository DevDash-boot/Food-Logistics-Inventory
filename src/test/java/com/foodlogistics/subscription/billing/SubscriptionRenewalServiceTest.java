package com.foodlogistics.subscription.billing;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.subscription.plan.SubscriptionPlan;
import com.foodlogistics.subscription.plan.SubscriptionPlanRepository;
import com.foodlogistics.subscription.portone.PortOnePaymentGateway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

@SpringBootTest(properties = {
        "JWT_SECRET=0123456789012345678901234567890123456789012345678901234567890123",
        "subscription.billing.scheduler-delay-ms=3600000"
})
@Transactional
class SubscriptionRenewalServiceTest {

    @Autowired
    private SubscriptionRenewalService subscriptionRenewalService;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private SubscriptionPlanRepository subscriptionPlanRepository;

    @Autowired
    private BillingKeyRepository billingKeyRepository;

    @Autowired
    private SubscriptionRepository subscriptionRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @MockitoBean
    private PortOnePaymentGateway portOnePaymentGateway;

    @Test
    void successfulRenewalMarksPaymentPaidAndExtendsSubscription() {
        DueFixture fixture = createDueActiveSubscription("renewal-paid");
        LocalDateTime renewalPaidAt = LocalDateTime.now();

        given(portOnePaymentGateway.getPayment(fixture.renewalPaymentId()))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(
                        fixture.renewalPaymentId(),
                        "PAID",
                        fixture.amount(),
                        renewalPaidAt
                ));

        subscriptionRenewalService.processDueRenewals();

        Payment renewalPayment = paymentRepository
                .findByPaymentId(fixture.renewalPaymentId())
                .orElseThrow();
        Subscription subscription = subscriptionRepository
                .findById(fixture.subscriptionId())
                .orElseThrow();

        assertThat(renewalPayment.getStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(subscription.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(subscription.getCurrentPeriodStart()).isEqualTo(renewalPaidAt);
        assertThat(subscription.getCurrentPeriodEnd())
                .isEqualTo(renewalPaidAt.plusMonths(1));
        assertThat(subscription.getRetryCount()).isZero();
    }

    @Test
    void failedInitialRenewalMovesSubscriptionToPastDue() {
        DueFixture fixture = createDueActiveSubscription("renewal-failed");

        given(portOnePaymentGateway.getPayment(fixture.renewalPaymentId()))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(
                        fixture.renewalPaymentId(),
                        "FAILED",
                        fixture.amount(),
                        null
                ));

        subscriptionRenewalService.processDueRenewals();

        Payment renewalPayment = paymentRepository
                .findByPaymentId(fixture.renewalPaymentId())
                .orElseThrow();
        Subscription subscription = subscriptionRepository
                .findById(fixture.subscriptionId())
                .orElseThrow();

        assertThat(renewalPayment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(subscription.getStatus()).isEqualTo(SubscriptionStatus.PAST_DUE);
        assertThat(subscription.getRetryCount()).isZero();
        assertThat(subscription.getNextBillingAt()).isAfter(LocalDateTime.now());
    }

    @Test
    void successfulRetryFromPastDueRestoresActiveSubscription() {
        DueFixture fixture = createDueActiveSubscription("renewal-retry-paid");
        Subscription subscription = subscriptionRepository
                .findById(fixture.subscriptionId())
                .orElseThrow();

        LocalDateTime retryDueAt = LocalDateTime.now().minusMinutes(1);
        subscription.markPastDue(retryDueAt);
        subscriptionRepository.saveAndFlush(subscription);

        String billingPeriod = YearMonth.from(subscription.getCurrentPeriodEnd())
                .format(DateTimeFormatter.ofPattern("yyyyMM"));
        String retryPaymentId = "sub-" + subscription.getId()
                + "-" + billingPeriod
                + "-attempt-1";
        LocalDateTime retryPaidAt = LocalDateTime.now();

        given(portOnePaymentGateway.getPayment(retryPaymentId))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(
                        retryPaymentId,
                        "PAID",
                        fixture.amount(),
                        retryPaidAt
                ));

        subscriptionRenewalService.processDueRenewals();

        Payment retryPayment = paymentRepository
                .findByPaymentId(retryPaymentId)
                .orElseThrow();
        Subscription updatedSubscription = subscriptionRepository
                .findById(fixture.subscriptionId())
                .orElseThrow();

        assertThat(retryPayment.getStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(updatedSubscription.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(updatedSubscription.getRetryCount()).isZero();
        assertThat(updatedSubscription.getCurrentPeriodStart()).isEqualTo(retryPaidAt);
        assertThat(updatedSubscription.getCurrentPeriodEnd())
                .isEqualTo(retryPaidAt.plusMonths(1));
    }

    @Test
    @org.springframework.transaction.annotation.Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED
    )
    void concurrentSchedulerRunsCreateOnlyOneRenewalPayment() throws Exception {
        DueFixture fixture = createDueActiveSubscription("renewal-concurrent");
        LocalDateTime renewalPaidAt = LocalDateTime.now();

        java.util.concurrent.CountDownLatch bothRequestsReachedPortOne =
                new java.util.concurrent.CountDownLatch(2);
        java.util.concurrent.CountDownLatch releaseRequests =
                new java.util.concurrent.CountDownLatch(1);

        given(portOnePaymentGateway.getPayment(fixture.renewalPaymentId()))
                .willAnswer(invocation -> {
                    bothRequestsReachedPortOne.countDown();
                    if (!releaseRequests.await(10, java.util.concurrent.TimeUnit.SECONDS)) {
                        throw new IllegalStateException("동시 스케줄러 대기 시간 초과");
                    }
                    return new PortOnePaymentGateway.PaymentDetails(
                            fixture.renewalPaymentId(),
                            "PAID",
                            fixture.amount(),
                            renewalPaidAt
                    );
                });

        long paymentCountBefore = paymentRepository.count();
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);

        try {
            var first = executor.submit(subscriptionRenewalService::processDueRenewals);
            var second = executor.submit(subscriptionRenewalService::processDueRenewals);

            assertThat(bothRequestsReachedPortOne.await(
                    10,
                    java.util.concurrent.TimeUnit.SECONDS
            )).isTrue();

            releaseRequests.countDown();
            first.get(15, java.util.concurrent.TimeUnit.SECONDS);
            second.get(15, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            releaseRequests.countDown();
            executor.shutdownNow();
        }

        Payment renewalPayment = paymentRepository
                .findByPaymentId(fixture.renewalPaymentId())
                .orElseThrow();
        Subscription subscription = subscriptionRepository
                .findById(fixture.subscriptionId())
                .orElseThrow();

        assertThat(paymentRepository.count()).isEqualTo(paymentCountBefore + 1);
        assertThat(renewalPayment.getStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(subscription.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(subscription.getCurrentPeriodStart()
                .truncatedTo(java.time.temporal.ChronoUnit.MILLIS))
                .isEqualTo(renewalPaidAt.truncatedTo(java.time.temporal.ChronoUnit.MILLIS));
    }

    @Test
    void thirdFailedRetryCancelsSubscription() {
        DueFixture fixture = createDueActiveSubscription("renewal-retry-limit");
        Subscription subscription = subscriptionRepository
                .findById(fixture.subscriptionId())
                .orElseThrow();

        LocalDateTime retryDueAt = LocalDateTime.now().minusMinutes(1);
        subscription.markPastDue(retryDueAt);
        subscription.recordRenewalRetryFailure(retryDueAt, 3);
        subscription.recordRenewalRetryFailure(retryDueAt, 3);
        subscriptionRepository.saveAndFlush(subscription);

        String billingPeriod = YearMonth.from(subscription.getCurrentPeriodEnd())
                .format(DateTimeFormatter.ofPattern("yyyyMM"));
        String thirdRetryPaymentId = "sub-" + subscription.getId()
                + "-" + billingPeriod
                + "-attempt-3";

        given(portOnePaymentGateway.getPayment(thirdRetryPaymentId))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(
                        thirdRetryPaymentId,
                        "FAILED",
                        fixture.amount(),
                        null
                ));

        subscriptionRenewalService.processDueRenewals();

        Payment retryPayment = paymentRepository
                .findByPaymentId(thirdRetryPaymentId)
                .orElseThrow();
        Subscription updatedSubscription = subscriptionRepository
                .findById(fixture.subscriptionId())
                .orElseThrow();

        assertThat(retryPayment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(updatedSubscription.getStatus()).isEqualTo(SubscriptionStatus.CANCELLED);
        assertThat(updatedSubscription.getRetryCount()).isEqualTo(3);
    }

    @Test
    void scheduledCancellationExpiresAfterCurrentPeriodEnds() {
        DueFixture fixture = createDueActiveSubscription("renewal-cancel-expiry");
        Subscription subscription = subscriptionRepository
                .findById(fixture.subscriptionId())
                .orElseThrow();

        subscription.requestCancellation(LocalDateTime.now());
        subscriptionRepository.saveAndFlush(subscription);

        subscriptionRenewalService.expireScheduledCancellations();

        Subscription updatedSubscription = subscriptionRepository
                .findById(fixture.subscriptionId())
                .orElseThrow();

        assertThat(updatedSubscription.getStatus()).isEqualTo(SubscriptionStatus.CANCELLED);
    }

    private DueFixture createDueActiveSubscription(String prefix) {
        String suffix = prefix + "-" + UUID.randomUUID();
        BigDecimal amount = new BigDecimal("200000");

        Organization organization = organizationRepository.save(
                new Organization("renewal-org-" + suffix)
        );
        User user = userRepository.save(new User(
                null,
                "renewal-user-" + suffix,
                "test-password",
                "갱신 테스트 사용자",
                organization,
                UserStatus.ACTIVE
        ));
        SubscriptionPlan plan = subscriptionPlanRepository.save(
                SubscriptionPlan.create(
                        "R-" + UUID.randomUUID(),
                        "갱신 테스트 플랜",
                        amount,
                        "KRW"
                )
        );
        BillingKey billingKey = billingKeyRepository.save(
                BillingKey.create(organization, "renewal-billing-" + suffix, "카드")
        );
        Subscription subscription = subscriptionRepository.save(
                Subscription.create(organization, plan, billingKey)
        );

        LocalDateTime firstPaidAt = LocalDateTime.now()
                .minusMonths(1)
                .minusMinutes(1);
        subscription.activate(firstPaidAt);

        Payment firstPayment = Payment.create(
                subscription,
                user,
                "initial-" + suffix,
                amount
        );
        firstPayment.markPaid(amount, firstPaidAt);
        paymentRepository.save(firstPayment);
        subscriptionRepository.saveAndFlush(subscription);

        String billingPeriod = YearMonth.from(subscription.getCurrentPeriodEnd())
                .format(DateTimeFormatter.ofPattern("yyyyMM"));
        String renewalPaymentId = "sub-" + subscription.getId()
                + "-" + billingPeriod
                + "-attempt-0";

        return new DueFixture(subscription.getId(), renewalPaymentId, amount);
    }

    private record DueFixture(
            Long subscriptionId,
            String renewalPaymentId,
            BigDecimal amount
    ) {
    }
}