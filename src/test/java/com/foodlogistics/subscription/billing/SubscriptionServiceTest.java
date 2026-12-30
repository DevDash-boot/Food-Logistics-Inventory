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
import com.foodlogistics.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.UUID;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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

    @Autowired
    private PaymentRefundService paymentRefundService;

    @Test
    void portOneTimeoutReturnsServiceUnavailable() {
        RecoveryFixture fixture = createRecoveryFixture("portone-timeout");

        given(portOnePaymentGateway.getPayment(fixture.paymentId()))
                .willThrow(notFoundException());

        doThrow(new ResourceAccessException("포트원 응답 시간 초과"))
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
                .isInstanceOfSatisfying(ApiException.class, error ->
                        assertThat(error.getErrorCode())
                                .isEqualTo(ErrorCode.PAYMENT_SERVICE_UNAVAILABLE)
                );

        // 응답이 유실됐을 수 있으므로 결제 대기 상태를 유지한다.
        assertThat(paymentRepository.findById(fixture.payment().getId())
                .orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.READY);
    }

    @Test
    void invalidBillingKeyReturnsInvalidState() {
        RecoveryFixture fixture = createRecoveryFixture("invalid-billing-key");

        given(portOnePaymentGateway.getPayment(fixture.paymentId()))
                .willThrow(notFoundException());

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

        doThrow(rejected).when(portOnePaymentGateway)
                .requestBillingPayment(
                        anyString(), anyString(), anyString(), anyString(),
                        anyString(), any(BigDecimal.class), anyString()
                );

        assertThatThrownBy(() -> subscriptionService.subscribe(
                fixture.organization().getId(),
                fixture.user().getId(),
                new SubscriptionReq(fixture.plan().getId(), fixture.billingKey())
        ))
                .isInstanceOfSatisfying(ApiException.class, error -> {
                    assertThat(error.getErrorCode())
                            .isEqualTo(ErrorCode.INVALID_STATE);
                    assertThat(error.getMessage())
                            .isEqualTo("사용할 수 없는 결제수단입니다.");
                });
    }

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
                .isInstanceOfSatisfying(ApiException.class, error ->
                        assertThat(error.getErrorCode())
                                .isEqualTo(ErrorCode.PAYMENT_SERVICE_UNAVAILABLE)
                );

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

    @Test
    void cancelSchedulesActiveSubscriptionAndRecordsAuditLog() {
        RecoveryFixture fixture = createRecoveryFixture("cancel");
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now();

        fixture.payment().markPaid(fixture.amount(), paidAt);
        fixture.subscription().activate(paidAt);

        SubscriptionRes result = subscriptionService.cancel(
                fixture.subscription().getId(),
                fixture.organization().getId(),
                fixture.user().getId()
        );

        assertThat(result.status()).isEqualTo(SubscriptionStatus.CANCEL_SCHEDULED);
        assertThat(fixture.subscription().getCancelRequestedAt()).isNotNull();

        var logs = auditLogRepository
                .searchByOrganization(fixture.organization().getId(), PageRequest.of(0, 20))
                .getContent();

        assertThat(logs)
                .extracting(AuditLog::getAction)
                .contains("SUBSCRIPTION_CANCEL_SCHEDULED");
    }

    @Test
    void resumeRestoresActiveSubscriptionAndRecordsAuditLog() {
        RecoveryFixture fixture = createRecoveryFixture("resume");
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now();

        fixture.payment().markPaid(fixture.amount(), paidAt);
        fixture.subscription().activate(paidAt);

        subscriptionService.cancel(
                fixture.subscription().getId(),
                fixture.organization().getId(),
                fixture.user().getId()
        );

        SubscriptionRes result = subscriptionService.resume(
                fixture.subscription().getId(),
                fixture.organization().getId(),
                fixture.user().getId()
        );

        assertThat(result.status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(fixture.subscription().getCancelRequestedAt()).isNull();

        var logs = auditLogRepository
                .searchByOrganization(fixture.organization().getId(), PageRequest.of(0, 20))
                .getContent();

        assertThat(logs)
                .extracting(AuditLog::getAction)
                .contains("SUBSCRIPTION_CANCEL_SCHEDULED", "SUBSCRIPTION_CANCEL_RESUMED");
    }

    @Test
    @org.springframework.transaction.annotation.Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED
    )
    void concurrentRefundRequestsAreNotProcessedTwice() throws Exception {
        RecoveryFixture fixture = createRecoveryFixture("refund-concurrent");
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now();

        fixture.payment().markPaid(fixture.amount(), paidAt);
        fixture.subscription().activate(paidAt);
        paymentRepository.saveAndFlush(fixture.payment());
        subscriptionRepository.saveAndFlush(fixture.subscription());

        String reason = "동시 환불 테스트";
        java.util.concurrent.CountDownLatch firstLookupReachedPortOne =
                new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch releaseFirstLookup =
                new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch secondRequestStarted =
                new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger lookupCount =
                new java.util.concurrent.atomic.AtomicInteger();

        given(portOnePaymentGateway.getPayment(fixture.paymentId()))
                .willAnswer(invocation -> {
                    if (lookupCount.incrementAndGet() == 1) {
                        firstLookupReachedPortOne.countDown();
                        if (!releaseFirstLookup.await(
                                10, java.util.concurrent.TimeUnit.SECONDS
                        )) {
                            throw new IllegalStateException("환불 동시 요청 대기 시간 초과");
                        }
                    }
                    return new PortOnePaymentGateway.PaymentDetails(
                            fixture.paymentId(),
                            "PAID",
                            fixture.amount(),
                            paidAt
                    );
                });

        given(portOnePaymentGateway.cancelPayment(eq(fixture.paymentId()), eq(reason), anyString()))
                .willReturn(new PortOnePaymentGateway.CancellationDetails("REQUESTED"));

        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);

        try {
            var first = executor.submit(() -> paymentRefundService.refund(
                    fixture.payment().getId(),
                    fixture.organization().getId(),
                    fixture.user().getId(),
                    reason
            ));

            assertThat(firstLookupReachedPortOne.await(
                    10, java.util.concurrent.TimeUnit.SECONDS
            )).isTrue();

            var second = executor.submit(() -> {
                secondRequestStarted.countDown();
                return paymentRefundService.refund(
                        fixture.payment().getId(),
                        fixture.organization().getId(),
                        fixture.user().getId(),
                        reason
                );
            });

            assertThat(secondRequestStarted.await(
                    10, java.util.concurrent.TimeUnit.SECONDS
            )).isTrue();

            releaseFirstLookup.countDown();

            assertThat(first.get(15, java.util.concurrent.TimeUnit.SECONDS).status())
                    .isEqualTo(PaymentStatus.REFUND_PENDING);

            assertThat(second.get(15, java.util.concurrent.TimeUnit.SECONDS).status())
                    .isEqualTo(PaymentStatus.REFUND_PENDING);
        } finally {
            releaseFirstLookup.countDown();
            executor.shutdownNow();
        }

        assertThat(paymentRepository.findById(fixture.payment().getId())
                .orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.REFUND_PENDING);

        // 두 요청이 같은 멱등 키를 보내 포트원에서 한 번만 취소된다.
        var requestKeys = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(portOnePaymentGateway, times(2))
                .cancelPayment(eq(fixture.paymentId()), eq(reason), requestKeys.capture());
        assertThat(requestKeys.getAllValues()).hasSize(2).containsOnly(requestKeys.getValue());
    }

    @Test
    void refundCompletesWhenPortOneCancellationSucceeds() {
        RecoveryFixture fixture = createRecoveryFixture("refund-success");
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now();

        fixture.payment().markPaid(fixture.amount(), paidAt);
        fixture.subscription().activate(paidAt);

        given(portOnePaymentGateway.getPayment(fixture.paymentId()))
                .willReturn(
                        new PortOnePaymentGateway.PaymentDetails(
                                fixture.paymentId(), "PAID", fixture.amount(), paidAt
                        ),
                        new PortOnePaymentGateway.PaymentDetails(
                                fixture.paymentId(), "CANCELLED", fixture.amount(), paidAt
                        )
                );
        given(portOnePaymentGateway.cancelPayment(eq(fixture.paymentId()), eq("테스트 환불"), anyString()))
                .willReturn(new PortOnePaymentGateway.CancellationDetails("SUCCEEDED"));

        PaymentRes result = paymentRefundService.refund(
                fixture.payment().getId(),
                fixture.organization().getId(),
                fixture.user().getId(),
                "테스트 환불"
        );

        assertThat(result.status()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(fixture.payment().getRefundedAmount())
                .isEqualByComparingTo(fixture.amount());
        assertThat(fixture.subscription().getStatus())
                .isEqualTo(SubscriptionStatus.CANCELLED);

        verify(portOnePaymentGateway).cancelPayment(eq(fixture.paymentId()), eq("테스트 환불"), anyString());
    }

    @Test
    void refundedPaymentCannotBeRefundedAgain() {
        RecoveryFixture fixture = createRecoveryFixture("refund-repeat");
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now();

        fixture.payment().markPaid(fixture.amount(), paidAt);
        fixture.subscription().activate(paidAt);

        given(portOnePaymentGateway.getPayment(fixture.paymentId()))
                .willReturn(
                        new PortOnePaymentGateway.PaymentDetails(
                                fixture.paymentId(), "PAID", fixture.amount(), paidAt
                        ),
                        new PortOnePaymentGateway.PaymentDetails(
                                fixture.paymentId(), "CANCELLED", fixture.amount(), paidAt
                        )
                );
        given(portOnePaymentGateway.cancelPayment(eq(fixture.paymentId()), eq("재환불 테스트"), anyString()))
                .willReturn(new PortOnePaymentGateway.CancellationDetails("SUCCEEDED"));

        paymentRefundService.refund(
                fixture.payment().getId(),
                fixture.organization().getId(),
                fixture.user().getId(),
                "재환불 테스트"
        );

        assertThatThrownBy(() -> paymentRefundService.refund(
                fixture.payment().getId(),
                fixture.organization().getId(),
                fixture.user().getId(),
                "재환불 테스트"
        ))
                .isInstanceOfSatisfying(ApiException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.CONFLICT));

        verify(portOnePaymentGateway, times(1))
                .cancelPayment(eq(fixture.paymentId()), eq("재환불 테스트"), anyString());
    }

    @Test
    void refundForAnotherOrganizationIsNotFound() {
        RecoveryFixture fixture = createRecoveryFixture("refund-other-org");
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now();

        fixture.payment().markPaid(fixture.amount(), paidAt);
        fixture.subscription().activate(paidAt);

        Organization otherOrganization = organizationRepository.save(
                new Organization("other-refund-org-" + UUID.randomUUID())
        );

        assertThatThrownBy(() -> paymentRefundService.refund(
                fixture.payment().getId(),
                otherOrganization.getId(),
                fixture.user().getId(),
                "다른 조직 환불 테스트"
        ))
                .isInstanceOfSatisfying(ApiException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND));

        verifyNoInteractions(portOnePaymentGateway);
    }

    @Test
    void alreadyScheduledSubscriptionCannotBeCancelledAgain() {
        RecoveryFixture fixture = createRecoveryFixture("cancel-invalid-state");
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now();

        fixture.payment().markPaid(fixture.amount(), paidAt);
        fixture.subscription().activate(paidAt);

        subscriptionService.cancel(
                fixture.subscription().getId(),
                fixture.organization().getId(),
                fixture.user().getId()
        );

        assertThatThrownBy(() -> subscriptionService.cancel(
                fixture.subscription().getId(),
                fixture.organization().getId(),
                fixture.user().getId()
        ))
                .isInstanceOfSatisfying(ApiException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE));
    }

    @Test
    void activeSubscriptionCannotBeResumed() {
        RecoveryFixture fixture = createRecoveryFixture("resume-invalid-state");
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now();

        fixture.payment().markPaid(fixture.amount(), paidAt);
        fixture.subscription().activate(paidAt);

        assertThatThrownBy(() -> subscriptionService.resume(
                fixture.subscription().getId(),
                fixture.organization().getId(),
                fixture.user().getId()
        ))
                .isInstanceOfSatisfying(ApiException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE));
    }

    @Test
    void refundRemainsPendingWhenPortOneCancellationIsRequested() {
        RecoveryFixture fixture = createRecoveryFixture("refund-pending");
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now();

        fixture.payment().markPaid(fixture.amount(), paidAt);
        fixture.subscription().activate(paidAt);

        given(portOnePaymentGateway.getPayment(fixture.paymentId()))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(
                        fixture.paymentId(), "PAID", fixture.amount(), paidAt
                ));
        given(portOnePaymentGateway.cancelPayment(eq(fixture.paymentId()), eq("테스트 환불"), anyString()))
                .willReturn(new PortOnePaymentGateway.CancellationDetails("REQUESTED"));

        PaymentRes result = paymentRefundService.refund(
                fixture.payment().getId(),
                fixture.organization().getId(),
                fixture.user().getId(),
                "테스트 환불"
        );

        assertThat(result.status()).isEqualTo(PaymentStatus.REFUND_PENDING);
        assertThat(fixture.subscription().getStatus())
                .isEqualTo(SubscriptionStatus.ACTIVE);
    }

    @Test
    void refundIsRejectedAfterSevenDays() {
        RecoveryFixture fixture = createRecoveryFixture("refund-expired");
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now().minusDays(8);

        fixture.payment().markPaid(fixture.amount(), paidAt);
        fixture.subscription().activate(paidAt);

        assertThatThrownBy(() -> paymentRefundService.refund(
                fixture.payment().getId(),
                fixture.organization().getId(),
                fixture.user().getId(),
                "기간 초과 환불 테스트"
        )).isInstanceOf(ApiException.class);
    }

    @Test
    void refundIsRejectedAfterBusinessUse() {
        RecoveryFixture fixture = createRecoveryFixture("refund-used");
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now();

        fixture.payment().markPaid(fixture.amount(), paidAt);
        fixture.subscription().activate(paidAt);
        fixture.subscription().recordBusinessMutation(paidAt.plusSeconds(1));

        assertThatThrownBy(() -> paymentRefundService.refund(
                fixture.payment().getId(),
                fixture.organization().getId(),
                fixture.user().getId(),
                "사용 후 환불 테스트"
        )).isInstanceOf(ApiException.class);
    }

    @Test
    void pendingRefundCompletesWhenPortOneConfirmsCancellation() {
        RecoveryFixture fixture = createRecoveryFixture("refund-recovery");
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now();

        fixture.payment().markPaid(fixture.amount(), paidAt);
        fixture.subscription().activate(paidAt);

        fixture.payment().requestRefund(
                "테스트 환불",
                fixture.user().getId(),
                paidAt
        );

        given(portOnePaymentGateway.getPayment(fixture.paymentId()))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(
                        fixture.paymentId(),
                        "CANCELLED",
                        fixture.amount(),
                        paidAt
                ));

        PaymentRes result = paymentRefundService.refund(
                fixture.payment().getId(),
                fixture.organization().getId(),
                fixture.user().getId(),
                "테스트 환불"
        );

        assertThat(result.status()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(fixture.subscription().getStatus())
                .isEqualTo(SubscriptionStatus.CANCELLED);

        // 포트원에서 이미 취소했으므로 재전송하지 않는다.
        verify(portOnePaymentGateway, never())
                .cancelPayment(anyString(), anyString(), anyString());
    }

    @Test
    void pendingRefundIsRetriedWithTheSameRequestKey() {
        RecoveryFixture fixture = createPaidFixture("refund-pending-repeat");
        givenPortOnePaid(fixture);
        given(portOnePaymentGateway.cancelPayment(anyString(), anyString(), anyString()))
                .willThrow(new ResourceAccessException("포트원 응답 시간 초과"))
                .willAnswer(invocation -> cancelSucceeded(fixture));

        // 취소 응답을 받지 못하면 환불 대기 상태로 남는다.
        assertThatThrownBy(() -> refund(fixture)).isInstanceOfSatisfying(ApiException.class, exception ->
                assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.PAYMENT_SERVICE_UNAVAILABLE));
        assertThat(fixture.payment().getStatus()).isEqualTo(PaymentStatus.REFUND_PENDING);

        assertThat(refund(fixture).status()).isEqualTo(PaymentStatus.REFUNDED);

        var requestKeys = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(portOnePaymentGateway, times(2))
                .cancelPayment(anyString(), anyString(), requestKeys.capture());
        assertThat(requestKeys.getAllValues()).containsOnly(requestKeys.getValue());
    }

    @Test
    void failedCancellationReturnsPaymentToPaidAndCanBeRequestedAgain() {
        RecoveryFixture fixture = createPaidFixture("refund-failed");
        givenPortOnePaid(fixture);
        given(portOnePaymentGateway.cancelPayment(anyString(), anyString(), anyString()))
                .willReturn(new PortOnePaymentGateway.CancellationDetails("FAILED"))
                .willAnswer(invocation -> cancelSucceeded(fixture));

        assertThatThrownBy(() -> refund(fixture)).isInstanceOf(ApiException.class);
        assertThat(fixture.payment().getStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(fixture.payment().getRefundRequestedAt()).isNull();
        assertThat(fixture.subscription().getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);

        assertThat(refund(fixture).status()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(auditLogRepository
                .searchByOrganization(fixture.organization().getId(), PageRequest.of(0, 20)).getContent())
                .extracting(AuditLog::getAction).contains("PAYMENT_REFUND_FAILED");
    }

    @Test
    void pendingRefundCompletesAfterSubscriptionAlreadyEnded() {
        RecoveryFixture fixture = createPaidFixture("refund-ended");
        fixture.payment().requestRefund("테스트 환불", fixture.user().getId(), java.time.LocalDateTime.now());
        fixture.subscription().cancelByRefund();
        given(portOnePaymentGateway.getPayment(fixture.paymentId()))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(
                        fixture.paymentId(), "CANCELLED", fixture.amount(), java.time.LocalDateTime.now()));

        assertThat(refund(fixture).status()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(fixture.subscription().getStatus()).isEqualTo(SubscriptionStatus.CANCELLED);
    }

    @Test
    void cancellationWebhookCompletesRefundOfEndedSubscription() {
        RecoveryFixture fixture = createPaidFixture("refund-ended-webhook");
        fixture.payment().requestRefund("테스트 환불", fixture.user().getId(), java.time.LocalDateTime.now());
        fixture.subscription().cancelByRefund();

        paymentRefundService.completePendingRefund(fixture.paymentId(),
                new PortOnePaymentGateway.PaymentDetails(
                        fixture.paymentId(), "CANCELLED", fixture.amount(), java.time.LocalDateTime.now()));

        assertThat(fixture.payment().getStatus()).isEqualTo(PaymentStatus.REFUNDED);
    }

    private RecoveryFixture createPaidFixture(String prefix) {
        RecoveryFixture fixture = createRecoveryFixture(prefix);
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now();
        fixture.payment().markPaid(fixture.amount(), paidAt);
        fixture.subscription().activate(paidAt);
        return fixture;
    }

    private void givenPortOnePaid(RecoveryFixture fixture) {
        givenPortOneStatus(fixture, "PAID");
    }

    private void givenPortOneStatus(RecoveryFixture fixture, String status) {
        doReturn(new PortOnePaymentGateway.PaymentDetails(
                fixture.paymentId(), status, fixture.amount(), java.time.LocalDateTime.now()))
                .when(portOnePaymentGateway).getPayment(fixture.paymentId());
    }

    // 취소에 성공한 뒤에는 포트원 조회도 취소 상태를 반환한다.
    private PortOnePaymentGateway.CancellationDetails cancelSucceeded(RecoveryFixture fixture) {
        givenPortOneStatus(fixture, "CANCELLED");
        return new PortOnePaymentGateway.CancellationDetails("SUCCEEDED");
    }

    private PaymentRes refund(RecoveryFixture fixture) {
        return paymentRefundService.refund(fixture.payment().getId(), fixture.organization().getId(),
                fixture.user().getId(), "테스트 환불");
    }

    @Test
    void newBillingKeyAfterUnknownResultCompletesWhenOldPaymentWasPaid() {
        RecoveryFixture fixture = createRecoveryFixture("new-key-paid");
        givenPortOnePaid(fixture);

        SubscriptionRes result = subscribeWith(fixture, "new-billing-" + UUID.randomUUID());

        assertThat(result.status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(fixture.payment().getStatus()).isEqualTo(PaymentStatus.PAID);
        verifyNoBillingRequest();
    }

    @Test
    void newBillingKeyAfterUnknownResultStartsNewPaymentWhenOldPaymentFailed() {
        RecoveryFixture fixture = createRecoveryFixture("new-key-failed");
        String newBillingKey = "new-billing-" + UUID.randomUUID();
        given(portOnePaymentGateway.getBillingKeyDetails(newBillingKey))
                .willReturn(new PortOnePaymentGateway.BillingKeyDetails("새 카드"));
        given(portOnePaymentGateway.getPayment(anyString())).willAnswer(invocation -> {
            String paymentId = invocation.getArgument(0);
            boolean old = fixture.paymentId().equals(paymentId);
            return new PortOnePaymentGateway.PaymentDetails(paymentId, old ? "FAILED" : "PAID",
                    fixture.amount(), old ? null : java.time.LocalDateTime.now());
        });

        SubscriptionRes result = subscribeWith(fixture, newBillingKey);

        assertThat(result.id()).isEqualTo(fixture.subscription().getId());
        assertThat(result.status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(paymentRepository.findById(fixture.payment().getId()).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.FAILED);
        verify(portOnePaymentGateway).requestBillingPayment(eq(newBillingKey), anyString(), anyString(),
                anyString(), anyString(), any(BigDecimal.class), anyString());
    }

    @Test
    void newBillingKeyIsChargedWithTheSamePaymentIdWhenPortOneHasNoPayment() {
        RecoveryFixture fixture = createRecoveryFixture("new-key-missing");
        String newBillingKey = "new-billing-" + UUID.randomUUID();
        given(portOnePaymentGateway.getBillingKeyDetails(newBillingKey))
                .willReturn(new PortOnePaymentGateway.BillingKeyDetails("새 카드"));
        given(portOnePaymentGateway.getPayment(fixture.paymentId()))
                .willThrow(notFoundException())
                .willAnswer(invocation -> {
                    // 완료 처리는 DB를 다시 읽으므로 교체한 결제수단부터 반영
                    subscriptionRepository.flush();
                    return new PortOnePaymentGateway.PaymentDetails(
                            fixture.paymentId(), "PAID", fixture.amount(), java.time.LocalDateTime.now());
                });

        assertThat(subscribeWith(fixture, newBillingKey).status()).isEqualTo(SubscriptionStatus.ACTIVE);

        assertThat(subscriptionRepository.findById(fixture.subscription().getId()).orElseThrow()
                .getBillingKey().getPortoneBillingKey()).isEqualTo(newBillingKey);
        // 같은 결제 ID라 이전 요청이 늦게 도착해도 두 번 결제되지 않는다.
        verify(portOnePaymentGateway).requestBillingPayment(eq(newBillingKey), eq(fixture.paymentId()), anyString(),
                anyString(), anyString(), any(BigDecimal.class), anyString());
    }

    @Test
    void amountMismatchOnFirstPaymentFailsItAndAllowsAnotherBillingKey() {
        RecoveryFixture fixture = createRecoveryFixture("mismatch-first");
        fixture.payment().markFailed("이전 결제 실패");
        BigDecimal wrongAmount = fixture.amount().add(BigDecimal.ONE);
        given(portOnePaymentGateway.getBillingKeyDetails(anyString()))
                .willReturn(new PortOnePaymentGateway.BillingKeyDetails("카드"));
        given(portOnePaymentGateway.getPayment(anyString()))
                .willAnswer(invocation -> new PortOnePaymentGateway.PaymentDetails(
                        invocation.getArgument(0), "PAID", wrongAmount, java.time.LocalDateTime.now()))
                .willAnswer(invocation -> new PortOnePaymentGateway.PaymentDetails(
                        invocation.getArgument(0), "PAID", fixture.amount(), java.time.LocalDateTime.now()));
        given(portOnePaymentGateway.cancelPayment(anyString(), anyString(), anyString()))
                .willReturn(new PortOnePaymentGateway.CancellationDetails("SUCCEEDED"));

        assertThatThrownBy(() -> subscribeWith(fixture, fixture.billingKey()))
                .isInstanceOfSatisfying(ApiException.class, error ->
                        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVALID_STATE))
                .hasMessageContaining("결제를 취소했습니다");
        Payment mismatched = paymentRepository
                .findFirstBySubscription_IdOrderByIdDesc(fixture.subscription().getId()).orElseThrow();
        assertThat(mismatched.getId()).isNotEqualTo(fixture.payment().getId());
        assertThat(mismatched.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(mismatched.getFailureReason()).contains("금액 불일치", "취소 완료");
        assertThat(fixture.subscription().getStatus()).isEqualTo(SubscriptionStatus.PENDING);

        assertThat(subscribeWith(fixture, "new-billing-" + UUID.randomUUID()).status())
                .isEqualTo(SubscriptionStatus.ACTIVE);
    }

    @Test
    void amountMismatchOnRecoveryFailsItWithoutChargingAgain() {
        RecoveryFixture fixture = createRecoveryFixture("mismatch-recovery");
        given(portOnePaymentGateway.getPayment(fixture.paymentId()))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(fixture.paymentId(), "PAID",
                        fixture.amount().add(BigDecimal.ONE), java.time.LocalDateTime.now()));
        given(portOnePaymentGateway.cancelPayment(anyString(), anyString(), anyString()))
                .willThrow(new org.springframework.web.client.ResourceAccessException("timeout"));

        // 취소 결과를 몰라도 결제는 실패로 확정하고 운영자 확인을 안내한다.
        assertThatThrownBy(() -> subscribeWith(fixture, "new-billing-" + UUID.randomUUID()))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("운영자");
        assertThat(fixture.payment().getFailureReason()).contains("취소 확인 필요");

        assertThat(fixture.payment().getStatus()).isEqualTo(PaymentStatus.FAILED);
        // 이미 결제된 건이 있으므로 같은 요청에서 새 결제를 만들지 않는다.
        verifyNoBillingRequest();
        assertThat(auditLogRepository
                .searchByOrganization(fixture.organization().getId(), PageRequest.of(0, 20)).getContent())
                .extracting(AuditLog::getAction).containsExactly("PAYMENT_FAILED");
    }

    @Test
    void cancelledReadyPaymentIsClosedAndNewPaymentStarts() {
        RecoveryFixture fixture = createRecoveryFixture("cancelled-ready");
        given(portOnePaymentGateway.getBillingKeyDetails(anyString()))
                .willReturn(new PortOnePaymentGateway.BillingKeyDetails("카드"));
        given(portOnePaymentGateway.getPayment(anyString()))
                .willAnswer(invocation -> new PortOnePaymentGateway.PaymentDetails(
                        invocation.getArgument(0),
                        fixture.paymentId().equals(invocation.getArgument(0)) ? "CANCELLED" : "PAID",
                        fixture.amount(), java.time.LocalDateTime.now()));

        assertThat(subscribeWith(fixture, fixture.billingKey()).status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(fixture.payment().getStatus()).isEqualTo(PaymentStatus.FAILED);
    }

    @Test
    void paidResponseWithoutAmountKeepsPaymentReady() {
        RecoveryFixture fixture = createRecoveryFixture("missing-amount");
        given(portOnePaymentGateway.getPayment(fixture.paymentId()))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(
                        fixture.paymentId(), "PAID", null, java.time.LocalDateTime.now()));

        assertThatThrownBy(() -> subscribeWith(fixture, fixture.billingKey())).isInstanceOf(ApiException.class);
        assertThat(fixture.payment().getStatus()).isEqualTo(PaymentStatus.READY);
    }

    private SubscriptionRes subscribeWith(RecoveryFixture fixture, String billingKey) {
        return subscriptionService.subscribe(fixture.organization().getId(), fixture.user().getId(),
                new SubscriptionReq(fixture.plan().getId(), billingKey));
    }

    private void verifyNoBillingRequest() {
        verify(portOnePaymentGateway, never()).requestBillingPayment(anyString(), anyString(), anyString(),
                anyString(), anyString(), any(BigDecimal.class), anyString());
    }

    @Test
    void cancelledSubscriptionCanReuseSameBillingKey() {
        RecoveryFixture fixture = createRecoveryFixture("reuse-billing-key");
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now();

        fixture.payment().markPaid(fixture.amount(), paidAt);
        fixture.subscription().activate(paidAt);
        fixture.subscription().cancelByRefund();

        given(portOnePaymentGateway.getBillingKeyDetails(fixture.billingKey()))
                .willReturn(new PortOnePaymentGateway.BillingKeyDetails("카드"));

        given(portOnePaymentGateway.getPayment(anyString()))
                .willAnswer(invocation -> new PortOnePaymentGateway.PaymentDetails(
                        invocation.getArgument(0),
                        "PAID",
                        fixture.amount(),
                        paidAt
                ));

        SubscriptionRes result = subscriptionService.subscribe(
                fixture.organization().getId(),
                fixture.user().getId(),
                new SubscriptionReq(
                        fixture.plan().getId(),
                        fixture.billingKey()
                )
        );

        assertThat(result.status()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(result.id()).isNotEqualTo(fixture.subscription().getId());

        Subscription saved = subscriptionRepository.findById(result.id())
                .orElseThrow();

        assertThat(saved.getBillingKey().getId())
                .isEqualTo(fixture.subscription().getBillingKey().getId());
    }

    @Test
    void failedFirstPaymentCanRetryWithNewBillingKey() {
        RecoveryFixture fixture = createRecoveryFixture("change-billing-key");
        java.time.LocalDateTime paidAt = java.time.LocalDateTime.now();

        // 기존 첫 결제는 실패한 상태로 만든다.
        fixture.payment().markFailed("첫 결제 실패");

        String newBillingKey = "new-billing-" + UUID.randomUUID();

        given(portOnePaymentGateway.getBillingKeyDetails(newBillingKey))
                .willReturn(new PortOnePaymentGateway.BillingKeyDetails("카드"));

        given(portOnePaymentGateway.getPayment(anyString()))
                .willAnswer(invocation -> new PortOnePaymentGateway.PaymentDetails(
                        invocation.getArgument(0),
                        "PAID",
                        fixture.amount(),
                        paidAt
                ));

        SubscriptionRes result = subscriptionService.subscribe(
                fixture.organization().getId(),
                fixture.user().getId(),
                new SubscriptionReq(fixture.plan().getId(), newBillingKey)
        );

        assertThat(result.id()).isEqualTo(fixture.subscription().getId());
        assertThat(result.status()).isEqualTo(SubscriptionStatus.ACTIVE);

        Subscription saved = subscriptionRepository.findById(result.id())
                .orElseThrow();

        assertThat(saved.getBillingKey().getPortoneBillingKey())
                .isEqualTo(newBillingKey);

        // 실제 결제 요청에도 새 빌링키가 사용되는지 확인한다.
        verify(portOnePaymentGateway, times(1)).requestBillingPayment(
                eq(newBillingKey),
                anyString(),
                anyString(),
                anyString(),
                anyString(),
                eq(fixture.amount()),
                anyString()
        );
    }

    @Test
    void pastDueSubscriptionCanChangeBillingKey() {
        RecoveryFixture fixture = createRecoveryFixture("past-due-change");
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        java.time.LocalDateTime nextRetry = now.plusDays(1);

        fixture.payment().markPaid(fixture.amount(), now);
        fixture.subscription().activate(now);
        fixture.subscription().markPastDue(nextRetry);

        String newBillingKey = "new-billing-" + UUID.randomUUID();

        given(portOnePaymentGateway.getBillingKeyDetails(newBillingKey))
                .willReturn(new PortOnePaymentGateway.BillingKeyDetails("카드"));

        SubscriptionRes result = subscriptionService.changeBillingKey(
                fixture.subscription().getId(),
                fixture.organization().getId(),
                fixture.user().getId(),
                newBillingKey
        );

        assertThat(result.status()).isEqualTo(SubscriptionStatus.PAST_DUE);

        Subscription saved = subscriptionRepository.findById(result.id())
                .orElseThrow();

        assertThat(saved.getBillingKey().getPortoneBillingKey())
                .isEqualTo(newBillingKey);

        // 결제수단을 바꿔도 기존 재시도 일정은 유지한다.
        assertThat(saved.getNextBillingAt()).isEqualTo(nextRetry);
        assertThat(saved.getRetryCount()).isZero();
    }

    @Test
    void billingKeyChangeIsRejectedWhileRenewalPaymentIsReady() {
        RecoveryFixture fixture = createRecoveryFixture("past-due-ready");
        java.time.LocalDateTime now = java.time.LocalDateTime.now();

        fixture.payment().markPaid(fixture.amount(), now);
        fixture.subscription().activate(now);
        fixture.subscription().markPastDue(now.plusDays(1));

        // 갱신 결제가 이미 진행 중인 상황을 만든다.
        paymentRepository.save(Payment.create(
                fixture.subscription(),
                fixture.user(),
                "renewal-ready-" + UUID.randomUUID(),
                fixture.amount()
        ));

        String newBillingKey = "new-billing-" + UUID.randomUUID();

        given(portOnePaymentGateway.getBillingKeyDetails(newBillingKey))
                .willReturn(new PortOnePaymentGateway.BillingKeyDetails("카드"));

        assertThatThrownBy(() -> subscriptionService.changeBillingKey(
                fixture.subscription().getId(),
                fixture.organization().getId(),
                fixture.user().getId(),
                newBillingKey
        )).isInstanceOfSatisfying(ApiException.class, exception ->
                assertThat(exception.getErrorCode())
                        .isEqualTo(ErrorCode.DUPLICATE_REQUEST));

        assertThat(fixture.subscription().getBillingKey().getPortoneBillingKey())
                .isEqualTo(fixture.billingKey());
    }

    @Test
    void otherOrganizationCannotChangeBillingKey() {
        RecoveryFixture fixture = createRecoveryFixture("foreign-change");
        java.time.LocalDateTime now = java.time.LocalDateTime.now();

        fixture.payment().markPaid(fixture.amount(), now);
        fixture.subscription().activate(now);
        fixture.subscription().markPastDue(now.plusDays(1));

        Organization otherOrganization = organizationRepository.save(
                new Organization("other-org-" + UUID.randomUUID())
        );

        String newBillingKey = "new-billing-" + UUID.randomUUID();

        given(portOnePaymentGateway.getBillingKeyDetails(newBillingKey))
                .willReturn(new PortOnePaymentGateway.BillingKeyDetails("카드"));

        // 다른 조직의 구독 결제수단은 변경할 수 없다.
        assertThatThrownBy(() -> subscriptionService.changeBillingKey(
                fixture.subscription().getId(),
                otherOrganization.getId(),
                fixture.user().getId(),
                newBillingKey
        )).isInstanceOfSatisfying(ApiException.class, exception ->
                assertThat(exception.getErrorCode())
                        .isEqualTo(ErrorCode.NOT_FOUND));

        assertThat(fixture.subscription().getBillingKey().getPortoneBillingKey())
                .isEqualTo(fixture.billingKey());
    }

    @Test
    void billingKeyFromAnotherOrganizationCannotBeReused() {
        RecoveryFixture fixture = createRecoveryFixture("foreign-billing-key");

        Organization otherOrganization = organizationRepository.save(
                new Organization("other-org-" + UUID.randomUUID())
        );

        User otherUser = userRepository.save(new User(
                null,
                "other-user-" + UUID.randomUUID(),
                "test-password",
                "다른 조직 사용자",
                otherOrganization,
                UserStatus.ACTIVE
        ));

        given(portOnePaymentGateway.getBillingKeyDetails(fixture.billingKey()))
                .willReturn(new PortOnePaymentGateway.BillingKeyDetails("카드"));

        assertThatThrownBy(() -> subscriptionService.subscribe(
                otherOrganization.getId(),
                otherUser.getId(),
                new SubscriptionReq(
                        fixture.plan().getId(),
                        fixture.billingKey()
                )
        )).isInstanceOfSatisfying(ApiException.class, exception ->
                assertThat(exception.getErrorCode())
                        .isEqualTo(ErrorCode.INVALID_STATE));

        // 다른 조직의 빌링키로 결제를 요청하지 않는다.
        verify(portOnePaymentGateway, never()).requestBillingPayment(
                anyString(),
                anyString(),
                anyString(),
                anyString(),
                anyString(),
                any(BigDecimal.class),
                anyString()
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
