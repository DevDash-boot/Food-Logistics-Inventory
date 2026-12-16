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
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.UUID;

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
        assertThat(savedPayment.getSubscription().getCurrentPeriodStart())
                .isEqualTo(paidAt);

        var logs = auditLogRepository
                .searchByOrganization(organization.getId(), PageRequest.of(0, 20))
                .getContent();

        assertThat(logs)
                .extracting(AuditLog::getAction)
                .containsExactlyInAnyOrder("PAYMENT_PAID", "SUBSCRIPTION_ACTIVATED");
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