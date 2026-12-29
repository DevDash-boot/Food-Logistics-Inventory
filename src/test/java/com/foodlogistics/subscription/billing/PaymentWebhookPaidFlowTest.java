package com.foodlogistics.subscription.billing;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.common.audit.AuditLog;
import com.foodlogistics.common.audit.AuditLogRepository;
import com.foodlogistics.subscription.plan.SubscriptionPlan;
import com.foodlogistics.subscription.plan.SubscriptionPlanRepository;
import com.foodlogistics.subscription.portone.PortOnePaymentGateway;
import com.foodlogistics.subscription.portone.PortOneWebhookPayload;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

@SpringBootTest(properties = {
        "JWT_SECRET=0123456789012345678901234567890123456789012345678901234567890123"
})
@Transactional
class PaymentWebhookPaidFlowTest {

    @Autowired
    private PaymentWebhookService paymentWebhookService;

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private SubscriptionPlanRepository subscriptionPlanRepository;

    @Autowired
    private BillingKeyRepository billingKeyRepository;

    @Autowired
    private SubscriptionRepository subscriptionRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @MockitoBean
    private PortOnePaymentGateway portOnePaymentGateway;

    @Autowired
    private PaymentCompletionService paymentCompletionService;

    @Autowired
    private PaymentWebhookEventRepository webhookEventRepository;

    @Test
    void mismatchedPaidWebhookIsRecordedWithoutChangingPaymentState() {
        String suffix = UUID.randomUUID().toString();
        BigDecimal amount = new BigDecimal("200000");
        LocalDateTime paidAt = LocalDateTime.now();

        Organization organization = organizationRepository.save(
                new Organization("webhook-mismatch-test-" + suffix)
        );
        User createdBy = createTestUser(organization, suffix);

        SubscriptionPlan plan = subscriptionPlanRepository.save(
                SubscriptionPlan.create(
                        "WHM-" + suffix,
                        "웹훅 금액 불일치 테스트 플랜",
                        amount,
                        "KRW"
                )
        );
        BillingKey billingKey = billingKeyRepository.save(
                BillingKey.create(organization, "billing-mismatch-" + suffix, "카드")
        );
        Subscription subscription = subscriptionRepository.save(
                Subscription.create(organization, plan, billingKey)
        );

        String paymentId = "webhook-mismatch-payment-" + suffix;
        paymentRepository.save(Payment.create(subscription, createdBy, paymentId, amount));

        given(portOnePaymentGateway.getPayment(paymentId))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(
                        paymentId,
                        "PAID",
                        amount.add(BigDecimal.ONE),
                        paidAt
                ));

        String eventId = "event-mismatch-" + suffix;
        PortOneWebhookPayload payload = new PortOneWebhookPayload(
                "Transaction.Paid",
                OffsetDateTime.now(),
                new PortOneWebhookPayload.Data(
                        "store-test",
                        paymentId,
                        "transaction-mismatch",
                        null
                )
        );

        paymentWebhookService.process(eventId, payload);

        Payment savedPayment = paymentRepository.findByPaymentId(paymentId).orElseThrow();

        assertThat(savedPayment.getStatus()).isEqualTo(PaymentStatus.READY);
        assertThat(savedPayment.getSubscription().getStatus()).isEqualTo(SubscriptionStatus.PENDING);
        assertThat(webhookEventRepository.existsByEventId(eventId)).isTrue();

        var logs = auditLogRepository
                .searchByOrganization(organization.getId(), PageRequest.of(0, 20))
                .getContent();

        assertThat(logs).isEmpty();
    }

    @Test
    void paidWebhookActivatesSubscriptionAndRecordsAuditLogsOnce() {
        String suffix = UUID.randomUUID().toString();
        BigDecimal amount = new BigDecimal("200000");
        LocalDateTime paidAt = LocalDateTime.now();

        Organization organization = organizationRepository.save(
                new Organization("webhook-test-" + suffix)
        );
        User createdBy = createTestUser(organization, suffix);

        SubscriptionPlan plan = subscriptionPlanRepository.save(
                SubscriptionPlan.create(
                        "WEBHOOK-" + suffix,
                        "웹훅 테스트 플랜",
                        amount,
                        "KRW"
                )
        );
        BillingKey billingKey = billingKeyRepository.save(
                BillingKey.create(organization, "billing-" + suffix, "카드")
        );
        Subscription subscription = subscriptionRepository.save(
                Subscription.create(organization, plan, billingKey)
        );

        String paymentId = "webhook-payment-" + suffix;
        paymentRepository.save(
                Payment.create(subscription, createdBy, paymentId, amount)
        );

        given(portOnePaymentGateway.getPayment(paymentId))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(
                        paymentId,
                        "PAID",
                        amount,
                        paidAt
                ));

        PortOneWebhookPayload payload = new PortOneWebhookPayload(
                "Transaction.Paid",
                OffsetDateTime.now(),
                new PortOneWebhookPayload.Data(
                        "store-test",
                        paymentId,
                        "transaction-test",
                        null
                )
        );

        String eventId = "event-" + suffix;
        paymentWebhookService.process(eventId, payload);
        paymentWebhookService.process(eventId, payload);

        Subscription completedAgain = paymentCompletionService.completePaidPayment(
                paymentId,
                new PortOnePaymentGateway.PaymentDetails(
                        paymentId,
                        "PAID",
                        amount,
                        paidAt
                )
        );

        assertThat(completedAgain.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);

        Payment savedPayment = paymentRepository.findByPaymentId(paymentId)
                .orElseThrow();

        assertThat(savedPayment.getStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(savedPayment.getSubscription().getStatus())
                .isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(savedPayment.getSubscription().getCurrentPeriodStart()
                .truncatedTo(ChronoUnit.MILLIS))
                .isEqualTo(paidAt.truncatedTo(ChronoUnit.MILLIS));

        var logs = auditLogRepository
                .searchByOrganization(organization.getId(), PageRequest.of(0, 20))
                .getContent();

        assertThat(logs)
                .extracting(AuditLog::getAction)
                .containsExactlyInAnyOrder("PAYMENT_PAID", "SUBSCRIPTION_ACTIVATED");
    }

    @Test
    void paidWebhookForPaidPaymentDoesNotChangePastDueSubscription() {
        String suffix = UUID.randomUUID().toString();
        BigDecimal amount = new BigDecimal("200000");
        LocalDateTime paidAt = LocalDateTime.now();

        Organization organization = organizationRepository.save(
                new Organization("webhook-past-due-test-" + suffix)
        );
        User createdBy = createTestUser(organization, suffix);
        SubscriptionPlan plan = subscriptionPlanRepository.save(
                SubscriptionPlan.create("WHPD-" + suffix, "연체 구독 웹훅 테스트", amount, "KRW")
        );
        BillingKey billingKey = billingKeyRepository.save(
                BillingKey.create(organization, "billing-past-due-" + suffix, "카드")
        );
        Subscription subscription = subscriptionRepository.save(
                Subscription.create(organization, plan, billingKey)
        );

        String paymentId = "webhook-past-due-payment-" + suffix;
        Payment payment = paymentRepository.save(
                Payment.create(subscription, createdBy, paymentId, amount)
        );

        payment.markPaid(amount, paidAt);
        paymentRepository.saveAndFlush(payment);

        ReflectionTestUtils.setField(subscription, "status", SubscriptionStatus.PAST_DUE);
        subscriptionRepository.saveAndFlush(subscription);

        given(portOnePaymentGateway.getPayment(paymentId))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(
                        paymentId, "PAID", amount, paidAt
                ));

        String eventId = "event-past-due-" + suffix;
        PortOneWebhookPayload payload = new PortOneWebhookPayload(
                "Transaction.Paid",
                OffsetDateTime.now(),
                new PortOneWebhookPayload.Data(
                        "store-test", paymentId, "transaction-past-due", null
                )
        );

        paymentWebhookService.process(eventId, payload);

        assertThat(paymentRepository.findByPaymentId(paymentId).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.PAID);
        assertThat(subscriptionRepository.findById(subscription.getId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionStatus.PAST_DUE);
        assertThat(webhookEventRepository.existsByEventId(eventId)).isTrue();

        var logs = auditLogRepository
                .searchByOrganization(organization.getId(), PageRequest.of(0, 20))
                .getContent();

        assertThat(logs).isEmpty();
    }

    @Test
    void paidWebhookForFailedDatabasePaymentIsRecordedWithoutRetryLoop() {
        String suffix = UUID.randomUUID().toString();
        BigDecimal amount = new BigDecimal("200000");
        LocalDateTime paidAt = LocalDateTime.now();

        Organization organization = organizationRepository.save(
                new Organization("webhook-state-mismatch-test-" + suffix)
        );
        User createdBy = createTestUser(organization, suffix);
        SubscriptionPlan plan = subscriptionPlanRepository.save(
                SubscriptionPlan.create("WHSM-" + suffix, "웹훅 상태 불일치 테스트", amount, "KRW")
        );
        BillingKey billingKey = billingKeyRepository.save(
                BillingKey.create(organization, "billing-state-mismatch-" + suffix, "카드")
        );
        Subscription subscription = subscriptionRepository.save(
                Subscription.create(organization, plan, billingKey)
        );

        String paymentId = "webhook-state-mismatch-payment-" + suffix;
        Payment payment = paymentRepository.save(
                Payment.create(subscription, createdBy, paymentId, amount)
        );
        payment.markFailed("기존 결제 실패 기록");

        given(portOnePaymentGateway.getPayment(paymentId))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(paymentId, "PAID", amount, paidAt));

        String eventId = "event-state-mismatch-" + suffix;
        PortOneWebhookPayload payload = new PortOneWebhookPayload(
                "Transaction.Paid",
                OffsetDateTime.now(),
                new PortOneWebhookPayload.Data("store-test", paymentId, "transaction-state-mismatch", null)
        );

        paymentWebhookService.process(eventId, payload);

        assertThat(paymentRepository.findByPaymentId(paymentId).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.FAILED);
        assertThat(subscriptionRepository.findById(subscription.getId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionStatus.PENDING);
        assertThat(webhookEventRepository.existsByEventId(eventId)).isTrue();
        assertThat(auditLogRepository
                .searchByOrganization(organization.getId(), PageRequest.of(0, 20))
                .getContent()).isEmpty();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentPaidWebhooksCompleteAndRecordAuditLogsOnlyOnce() throws Exception {
        String suffix = UUID.randomUUID().toString();
        BigDecimal amount = new BigDecimal("200000");
        LocalDateTime paidAt = LocalDateTime.now();

        Organization organization = organizationRepository.save(
                new Organization("webhook-concurrent-test-" + suffix)
        );
        User createdBy = createTestUser(organization, suffix);
        SubscriptionPlan plan = subscriptionPlanRepository.save(
                SubscriptionPlan.create("WHC-" + suffix, "동시 웹훅 테스트", amount, "KRW")
        );
        BillingKey billingKey = billingKeyRepository.save(
                BillingKey.create(organization, "billing-concurrent-" + suffix, "카드")
        );
        Subscription subscription = subscriptionRepository.save(
                Subscription.create(organization, plan, billingKey)
        );

        String paymentId = "webhook-concurrent-payment-" + suffix;
        paymentRepository.save(Payment.create(subscription, createdBy, paymentId, amount));

        PortOneWebhookPayload firstPayload = new PortOneWebhookPayload(
                "Transaction.Paid", OffsetDateTime.now(),
                new PortOneWebhookPayload.Data("store-test", paymentId, "tx-1", null)
        );
        PortOneWebhookPayload secondPayload = new PortOneWebhookPayload(
                "Transaction.Paid", OffsetDateTime.now(),
                new PortOneWebhookPayload.Data("store-test", paymentId, "tx-2", null)
        );

        CountDownLatch bothRequestsReachedPortOne = new CountDownLatch(2);
        CountDownLatch releaseRequests = new CountDownLatch(1);

        given(portOnePaymentGateway.getPayment(paymentId)).willAnswer(invocation -> {
            bothRequestsReachedPortOne.countDown();
            if (!releaseRequests.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("동시 요청 대기 시간 초과");
            }
            return new PortOnePaymentGateway.PaymentDetails(
                    paymentId, "PAID", amount, paidAt
            );
        });

        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() ->
                    paymentWebhookService.process("event-concurrent-1-" + suffix, firstPayload));
            var second = executor.submit(() ->
                    paymentWebhookService.process("event-concurrent-2-" + suffix, secondPayload));

            assertThat(bothRequestsReachedPortOne.await(10, TimeUnit.SECONDS)).isTrue();
            releaseRequests.countDown();

            first.get(15, TimeUnit.SECONDS);
            second.get(15, TimeUnit.SECONDS);
        } finally {
            releaseRequests.countDown();
            executor.shutdownNow();
        }

        assertThat(paymentRepository.findByPaymentId(paymentId).orElseThrow().getStatus())
                .isEqualTo(PaymentStatus.PAID);
        assertThat(subscriptionRepository.findById(subscription.getId()).orElseThrow().getStatus())
                .isEqualTo(SubscriptionStatus.ACTIVE);

        var logs = auditLogRepository
                .searchByOrganization(organization.getId(), PageRequest.of(0, 20))
                .getContent();

        assertThat(logs)
                .extracting(AuditLog::getAction)
                .containsExactlyInAnyOrder("PAYMENT_PAID", "SUBSCRIPTION_ACTIVATED");
    }

    @Test
    void cancelledWebhookCompletesPendingRefundExactlyOnce() {
        String suffix = UUID.randomUUID().toString();
        BigDecimal amount = new BigDecimal("200000");
        LocalDateTime paidAt = LocalDateTime.now();

        Organization organization = organizationRepository.save(
                new Organization("webhook-refund-test-" + suffix)
        );
        User createdBy = createTestUser(organization, suffix);
        SubscriptionPlan plan = subscriptionPlanRepository.save(
                SubscriptionPlan.create(
                        "WHR-" + suffix,
                        "환불 웹훅 테스트 플랜",
                        amount,
                        "KRW"
                )
        );
        BillingKey billingKey = billingKeyRepository.save(
                BillingKey.create(organization, "billing-refund-" + suffix, "카드")
        );
        Subscription subscription = subscriptionRepository.save(
                Subscription.create(organization, plan, billingKey)
        );

        String paymentId = "webhook-refund-payment-" + suffix;
        Payment payment = Payment.create(subscription, createdBy, paymentId, amount);
        payment.markPaid(amount, paidAt);
        payment.markRefundPending();
        subscription.activate(paidAt);
        paymentRepository.saveAndFlush(payment);
        subscriptionRepository.saveAndFlush(subscription);

        given(portOnePaymentGateway.getPayment(paymentId))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(
                        paymentId,
                        "CANCELLED",
                        amount,
                        paidAt
                ));

        String eventId = "event-refund-" + suffix;
        PortOneWebhookPayload payload = new PortOneWebhookPayload(
                "Transaction.Cancelled",
                OffsetDateTime.now(),
                new PortOneWebhookPayload.Data(
                        "store-test",
                        paymentId,
                        "transaction-refund-" + suffix,
                        null
                )
        );

        paymentWebhookService.process(eventId, payload);
        paymentWebhookService.process(eventId, payload);

        Payment savedPayment = paymentRepository.findByPaymentId(paymentId).orElseThrow();
        Subscription savedSubscription =
                subscriptionRepository.findById(subscription.getId()).orElseThrow();

        assertThat(savedPayment.getStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(savedPayment.getRefundedAmount()).isEqualByComparingTo(amount);
        assertThat(savedPayment.getRefundedAt()).isNotNull();
        assertThat(savedSubscription.getStatus()).isEqualTo(SubscriptionStatus.CANCELLED);
        assertThat(webhookEventRepository.existsByEventId(eventId)).isTrue();

        var logs = auditLogRepository
                .searchByOrganization(organization.getId(), PageRequest.of(0, 20))
                .getContent();

        assertThat(logs)
                .extracting(AuditLog::getAction)
                .containsExactlyInAnyOrder("PAYMENT_REFUNDED", "SUBSCRIPTION_CANCELLED");
    }

    @Test
    void cancelledWebhookRefundsPaidPaymentFromPortOne() {
        String suffix = UUID.randomUUID().toString();
        BigDecimal amount = new BigDecimal("200000");
        LocalDateTime paidAt = LocalDateTime.now()
                .truncatedTo(ChronoUnit.SECONDS);

        Organization organization = organizationRepository.save(
                new Organization("external-refund-" + suffix)
        );
        User createdBy = createTestUser(organization, suffix);

        SubscriptionPlan plan = subscriptionPlanRepository.save(
                SubscriptionPlan.create(
                        "EXT-" + suffix,
                        "외부 취소 테스트 플랜",
                        amount,
                        "KRW"
                )
        );

        BillingKey billingKey = billingKeyRepository.save(
                BillingKey.create(
                        organization,
                        "billing-external-" + suffix,
                        "카드"
                )
        );

        Subscription subscription = subscriptionRepository.save(
                Subscription.create(organization, plan, billingKey)
        );

        String paymentId = "external-payment-" + suffix;
        Payment payment = Payment.create(
                subscription, createdBy, paymentId, amount
        );

        // 앱의 환불 요청 없이 결제 완료 상태로 시작한다.
        payment.markPaid(amount, paidAt);
        subscription.activate(paidAt);

        paymentRepository.saveAndFlush(payment);
        subscriptionRepository.saveAndFlush(subscription);

        given(portOnePaymentGateway.getPayment(paymentId))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(
                        paymentId, "CANCELLED", amount, paidAt
                ));

        String eventId = "external-cancel-" + suffix;

        PortOneWebhookPayload payload = new PortOneWebhookPayload(
                "Transaction.Cancelled",
                OffsetDateTime.now(),
                new PortOneWebhookPayload.Data(
                        "store-test",
                        paymentId,
                        "transaction-external-" + suffix,
                        null
                )
        );

        // 같은 웹훅을 두 번 받아도 한 번만 처리한다.
        paymentWebhookService.process(eventId, payload);
        paymentWebhookService.process(eventId, payload);

        Payment savedPayment = paymentRepository
                .findByPaymentId(paymentId)
                .orElseThrow();

        Subscription savedSubscription = subscriptionRepository
                .findById(subscription.getId())
                .orElseThrow();

        assertThat(savedPayment.getStatus())
                .isEqualTo(PaymentStatus.REFUNDED);

        assertThat(savedPayment.getRefundedAmount())
                .isEqualByComparingTo(amount);

        assertThat(savedSubscription.getStatus())
                .isEqualTo(SubscriptionStatus.CANCELLED);

        assertThat(webhookEventRepository.existsByEventId(eventId))
                .isTrue();

        var logs = auditLogRepository
                .searchByOrganization(
                        organization.getId(), PageRequest.of(0, 20)
                )
                .getContent();

        assertThat(logs)
                .extracting(AuditLog::getAction)
                .containsExactlyInAnyOrder(
                        "PAYMENT_REFUNDED",
                        "SUBSCRIPTION_CANCELLED"
                );
    }

    @Test
    void failedWebhookMarksPaymentFailedAndRecordsAuditLog() {
        String suffix = UUID.randomUUID().toString();
        BigDecimal amount = new BigDecimal("200000");

        Organization organization = organizationRepository.save(
                new Organization("webhook-failed-test-" + suffix)
        );
        User createdBy = createTestUser(organization, suffix);

        SubscriptionPlan plan = subscriptionPlanRepository.save(
                SubscriptionPlan.create(
                        "WHF-" + suffix,
                        "웹훅 실패 테스트 플랜",
                        amount,
                        "KRW"
                )
        );
        BillingKey billingKey = billingKeyRepository.save(
                BillingKey.create(organization, "billing-failed-" + suffix, "카드")
        );
        Subscription subscription = subscriptionRepository.save(
                Subscription.create(organization, plan, billingKey)
        );

        String paymentId = "webhook-failed-payment-" + suffix;
        paymentRepository.save(
                Payment.create(subscription, createdBy, paymentId, amount)
        );

        given(portOnePaymentGateway.getPayment(paymentId))
                .willReturn(new PortOnePaymentGateway.PaymentDetails(
                        paymentId,
                        "FAILED",
                        amount,
                        null
                ));

        PortOneWebhookPayload payload = new PortOneWebhookPayload(
                "Transaction.Failed",
                OffsetDateTime.now(),
                new PortOneWebhookPayload.Data(
                        "store-test",
                        paymentId,
                        "transaction-failed-test",
                        null
                )
        );

        paymentWebhookService.process("failed-event-" + suffix, payload);

        Payment savedPayment = paymentRepository.findByPaymentId(paymentId)
                .orElseThrow();

        assertThat(savedPayment.getStatus()).isEqualTo(PaymentStatus.FAILED);
        assertThat(savedPayment.getSubscription().getStatus())
                .isEqualTo(SubscriptionStatus.PENDING);

        var logs = auditLogRepository
                .searchByOrganization(organization.getId(), PageRequest.of(0, 20))
                .getContent();

        assertThat(logs)
                .extracting(AuditLog::getAction)
                .containsExactly("PAYMENT_FAILED");
    }

    private User createTestUser(Organization organization, String suffix) {
        return userRepository.save(new User(
                null,
                "webhook-user-" + suffix,
                "test-password",
                "웹훅 테스트 사용자",
                organization,
                UserStatus.ACTIVE
        ));
    }
}
