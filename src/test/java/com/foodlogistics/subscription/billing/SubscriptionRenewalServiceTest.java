package com.foodlogistics.subscription.billing;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.subscription.plan.SubscriptionPlan;
import com.foodlogistics.subscription.plan.SubscriptionPlanRepository;
import com.foodlogistics.subscription.portone.PortOnePaymentGateway;
import com.foodlogistics.common.audit.AuditLogRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.data.domain.PageRequest;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;

@SpringBootTest(properties = {
        "JWT_SECRET=0123456789012345678901234567890123456789012345678901234567890123",
        "subscription.billing.scheduler-delay-ms=3600000"
})
@Transactional
class SubscriptionRenewalServiceTest {

    @Autowired
    private AuditLogRepository auditLogRepository;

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
    void cancellationReservedDuringRenewalKeepsReservationAndRecordsPayment() {
        DueFixture fixture = createDueActiveSubscription("renewal-cancel-race");
        LocalDateTime renewalPaidAt = LocalDateTime.now();

        // 포트원이 결제하는 사이 관리자가 해지를 예약한다.
        given(portOnePaymentGateway.getPayment(fixture.renewalPaymentId()))
                .willAnswer(invocation -> {
                    Subscription reserved = subscriptionRepository.findById(fixture.subscriptionId()).orElseThrow();
                    reserved.requestCancellation(LocalDateTime.now());
                    subscriptionRepository.saveAndFlush(reserved);
                    return new PortOnePaymentGateway.PaymentDetails(
                            fixture.renewalPaymentId(), "PAID", fixture.amount(), renewalPaidAt);
                });

        subscriptionRenewalService.processDueRenewals();

        Subscription subscription = subscriptionRepository.findById(fixture.subscriptionId()).orElseThrow();
        assertThat(paymentRepository.findByPaymentId(fixture.renewalPaymentId()).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.PAID);
        assertThat(subscription.getStatus()).isEqualTo(SubscriptionStatus.CANCEL_SCHEDULED);
        assertThat(subscription.getCurrentPeriodEnd()).isEqualTo(renewalPaidAt.plusMonths(1));

        // 결제한 기간이 남아 있으므로 만료 처리되지 않는다.
        subscriptionRenewalService.expireScheduledCancellations();
        assertThat(subscriptionRepository.findById(fixture.subscriptionId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionStatus.CANCEL_SCHEDULED);
    }

    @Test
    void amountMismatchOnRenewalCancelsPaymentAndMovesSubscriptionToPastDue() {
        DueFixture fixture = createDueActiveSubscription("renewal-mismatch");
        givenMismatchedRenewal(fixture);
        given(portOnePaymentGateway.cancelPayment(eq(fixture.renewalPaymentId()), anyString(), anyString()))
                .willReturn(new PortOnePaymentGateway.CancellationDetails("SUCCEEDED"));

        subscriptionRenewalService.processDueRenewals();

        Payment payment = paymentRepository.findByPaymentId(fixture.renewalPaymentId()).orElseThrow();
        Subscription subscription = subscriptionRepository.findById(fixture.subscriptionId()).orElseThrow();
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(payment.getFailureReason()).contains("금액 불일치", "취소 완료");
        assertThat(subscription.getStatus()).isEqualTo(SubscriptionStatus.PAST_DUE);
        assertThat(subscription.getNextBillingAt()).isAfter(LocalDateTime.now());
    }

    @Test
    void unconfirmedCancellationKeepsRenewalReadyUntilPortOneReportsCancelled() {
        DueFixture fixture = createDueActiveSubscription("renewal-mismatch-pending");
        givenMismatchedRenewal(fixture);
        given(portOnePaymentGateway.cancelPayment(eq(fixture.renewalPaymentId()), anyString(), anyString()))
                .willThrow(new org.springframework.web.client.ResourceAccessException("timeout"));

        subscriptionRenewalService.processDueRenewals();

        // 취소 확인 전에 실패로 바꾸면 다음 재시도에서 다시 청구된다.
        assertThat(paymentRepository.findByPaymentId(fixture.renewalPaymentId()).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.READY);
        assertThat(subscriptionRepository.findById(fixture.subscriptionId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionStatus.ACTIVE);

        given(portOnePaymentGateway.getPayment(fixture.renewalPaymentId()))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(fixture.renewalPaymentId(), "CANCELLED",
                        fixture.amount().add(BigDecimal.ONE), LocalDateTime.now()));
        subscriptionRenewalService.processDueRenewals();

        assertThat(paymentRepository.findByPaymentId(fixture.renewalPaymentId()).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.FAILED);
        assertThat(subscriptionRepository.findById(fixture.subscriptionId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionStatus.PAST_DUE);
    }

    private void givenMismatchedRenewal(DueFixture fixture) {
        given(portOnePaymentGateway.getPayment(fixture.renewalPaymentId()))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(fixture.renewalPaymentId(), "PAID",
                        fixture.amount().add(BigDecimal.ONE), LocalDateTime.now()));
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

        // 자동 갱신 실패가 감사 로그에 구분되어 기록되는지 확인한다.
        var logs = auditLogRepository.searchByOrganization(
                subscription.getOrganization().getId(),
                PageRequest.of(0, 100)
        );

        assertThat(logs.getContent())
                .anySatisfy(log -> {
                    assertThat(log.getAction())
                            .isEqualTo("SUBSCRIPTION_RENEWAL_FAILED");
                    assertThat(log.getTargetId())
                            .isEqualTo(subscription.getId());
                    assertThat(log.getChangeSummary())
                            .contains("자동 갱신 실패");
                });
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

        String retryPaymentId = SubscriptionRenewalService.renewalPaymentId(
                fixture.initialPaymentId(),
                billingPeriod,
                1
        );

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
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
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
                .isEqualTo(renewalPaidAt.truncatedTo(
                        java.time.temporal.ChronoUnit.MILLIS
                ));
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

        String thirdRetryPaymentId = SubscriptionRenewalService.renewalPaymentId(
                fixture.initialPaymentId(),
                billingPeriod,
                3
        );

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

    @Test
    void deletedBillingKeyMovesSubscriptionToPastDue() {
        DueFixture fixture = createDueActiveSubscription("deleted-key");

        // 포트원에 아직 결제가 생성되지 않은 상태를 재현한다.
        given(portOnePaymentGateway.getPayment(fixture.renewalPaymentId()))
                .willThrow(HttpClientErrorException.create(
                        HttpStatus.NOT_FOUND,
                        "Not Found",
                        HttpHeaders.EMPTY,
                        new byte[0],
                        StandardCharsets.UTF_8
                ));

        // 삭제된 빌링키 오류를 재현한다.
        byte[] body = """
                {"type":"BillingKeyAlreadyDeletedError","message":"Deleted"}
                """.getBytes(StandardCharsets.UTF_8);

        HttpClientErrorException rejected = HttpClientErrorException.create(
                HttpStatus.BAD_REQUEST,
                "Bad Request",
                HttpHeaders.EMPTY,
                body,
                StandardCharsets.UTF_8
        );

        JsonMapper mapper = JsonMapper.builder().build();

        rejected.setBodyConvertFunction(type ->
                mapper.readValue(body, type.toClass()));

        doThrow(rejected).when(portOnePaymentGateway).requestBillingPayment(
                anyString(), eq(fixture.renewalPaymentId()),
                anyString(), anyString(), anyString(),
                any(BigDecimal.class), anyString()
        );

        subscriptionRenewalService.processDueRenewals();

        Subscription subscription = subscriptionRepository
                .findById(fixture.subscriptionId())
                .orElseThrow();

        Payment payment = paymentRepository
                .findByPaymentId(fixture.renewalPaymentId())
                .orElseThrow();

        assertThat(subscription.getStatus()).isEqualTo(SubscriptionStatus.PAST_DUE);
        assertThat(subscription.getNextBillingAt()).isAfter(LocalDateTime.now());
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.FAILED);
    }

    @Test
    void authenticationFailureDoesNotMarkSubscriptionPastDue() {
        DueFixture fixture = createDueActiveSubscription("auth-failure");

        given(portOnePaymentGateway.getPayment(fixture.renewalPaymentId()))
                .willThrow(HttpClientErrorException.create(
                        HttpStatus.NOT_FOUND,
                        "Not Found",
                        HttpHeaders.EMPTY,
                        new byte[0],
                        StandardCharsets.UTF_8
                ));

        // 포트원 인증 오류는 고객 결제 실패로 확정하지 않는다.
        doThrow(HttpClientErrorException.create(
                HttpStatus.UNAUTHORIZED,
                "Unauthorized",
                HttpHeaders.EMPTY,
                new byte[0],
                StandardCharsets.UTF_8
        )).when(portOnePaymentGateway).requestBillingPayment(
                anyString(), eq(fixture.renewalPaymentId()),
                anyString(), anyString(), anyString(),
                any(BigDecimal.class), anyString()
        );

        subscriptionRenewalService.processDueRenewals();

        Subscription subscription = subscriptionRepository
                .findById(fixture.subscriptionId())
                .orElseThrow();

        Payment payment = paymentRepository
                .findByPaymentId(fixture.renewalPaymentId())
                .orElseThrow();

        assertThat(subscription.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.READY);
    }

    @Test
    void renewalPaymentIdIsStableAndUniquePerInitialPaymentAndAttempt() {
        String first = SubscriptionRenewalService.renewalPaymentId(
                "initial-payment-a", "202612", 0
        );

        String repeated = SubscriptionRenewalService.renewalPaymentId(
                "initial-payment-a", "202612", 0
        );

        String otherSubscription = SubscriptionRenewalService.renewalPaymentId(
                "initial-payment-b", "202612", 0
        );

        String otherPeriod = SubscriptionRenewalService.renewalPaymentId(
                "initial-payment-a", "202701", 0
        );

        String retry = SubscriptionRenewalService.renewalPaymentId(
                "initial-payment-a", "202612", 1
        );

        assertThat(first).isEqualTo(repeated);
        assertThat(first).isNotEqualTo(otherSubscription);
        assertThat(first).isNotEqualTo(otherPeriod);
        assertThat(first).isNotEqualTo(retry);
    }

    // 갱신 시점이 지난 활성 구독과 최초 결제를 준비한다.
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
                BillingKey.create(
                        organization,
                        "renewal-billing-" + suffix,
                        "카드"
                )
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

        // 최초 결제 ID를 기준으로 갱신 결제 ID를 생성한다.
        String renewalPaymentId = SubscriptionRenewalService.renewalPaymentId(
                firstPayment.getPaymentId(),
                billingPeriod,
                0
        );

        return new DueFixture(
                subscription.getId(),
                renewalPaymentId,
                firstPayment.getPaymentId(),
                amount
        );
    }

    private record DueFixture(
            Long subscriptionId,
            String renewalPaymentId,
            String initialPaymentId,
            BigDecimal amount
    ) {
    }
}