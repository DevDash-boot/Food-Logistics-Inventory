package com.foodlogistics.subscription.billing;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.account.organization.OrganizationRepository;
import com.foodlogistics.account.user.User;
import com.foodlogistics.account.user.UserRepository;
import com.foodlogistics.account.user.UserStatus;
import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import com.foodlogistics.returnquality.returnorder.ReturnSubscriptionFixture;
import com.foodlogistics.subscription.portone.PortOnePaymentGateway;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

@Tag("mysql")
@ActiveProfiles("prod")
@SpringBootTest
class SubscriptionRefundMysqlConcurrencyTest {

    @Autowired
    private OrganizationRepository organizationRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private SubscriptionRepository subscriptionRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private SubscriptionAccessService accessService;

    @Autowired
    private PaymentRefundService refundService;

    @Autowired
    private TransactionTemplate tx;

    @Autowired
    private EntityManager em;

    @MockitoBean
    private PortOnePaymentGateway gateway;

    // 업무 사용이 먼저 확정되면 환불을 거부한다.
    @Test
    void businessMutationBeforeRefundDeniesRefund() throws Exception {
        Fixture fixture = createFixture();

        var businessLocked = new CountDownLatch(1);
        var releaseBusiness = new CountDownLatch(1);
        var refundStarted = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);

        try {
            var business = executor.submit(() ->
                    tx.executeWithoutResult(status -> {
                        accessService.beginBusinessMutation(
                                fixture.organizationId()
                        );
                        businessLocked.countDown();
                        await(releaseBusiness);
                    })
            );

            assertThat(businessLocked.await(15, TimeUnit.SECONDS))
                    .isTrue();

            var refund = executor.submit(() -> {
                refundStarted.countDown();
                return refundService.refund(
                        fixture.paymentId(),
                        fixture.organizationId(),
                        fixture.userId(),
                        "동시 환불 테스트"
                );
            });

            assertThat(refundStarted.await(15, TimeUnit.SECONDS))
                    .isTrue();

            // 업무 트랜잭션이 구독 잠금을 보유하는 동안 환불은 대기한다.
            assertThatThrownBy(() -> refund.get(1, TimeUnit.SECONDS))
                    .isInstanceOf(TimeoutException.class);

            releaseBusiness.countDown();
            business.get(20, TimeUnit.SECONDS);

            Throwable failure = org.assertj.core.api.Assertions.catchThrowable(
                    () -> refund.get(20, TimeUnit.SECONDS)
            );

            assertThat(failure)
                    .isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(ApiException.class);

            assertThat(((ApiException) failure.getCause()).getErrorCode())
                    .isEqualTo(ErrorCode.CONFLICT);
        } finally {
            releaseBusiness.countDown();
            executor.shutdownNow();
        }
    }

    // 환불이 먼저 접수되면 처리 중인 업무 변경을 차단한다.
    @Test
    void pendingRefundDeniesBusinessMutation() throws Exception {
        Fixture fixture = createFixture();

        var refundPrepared = new CountDownLatch(1);
        var releaseGateway = new CountDownLatch(1);
        var executor = Executors.newSingleThreadExecutor();

        given(gateway.getPayment(fixture.portOnePaymentId()))
                .willAnswer(invocation -> {
                    refundPrepared.countDown();
                    await(releaseGateway);

                    return new PortOnePaymentGateway.PaymentDetails(
                            fixture.portOnePaymentId(),
                            "PAID",
                            fixture.amount(),
                            fixture.paidAt()
                    );
                });

        given(gateway.cancelPayment(
                org.mockito.ArgumentMatchers.eq(fixture.portOnePaymentId()),
                org.mockito.ArgumentMatchers.eq("동시 환불 테스트"),
                org.mockito.ArgumentMatchers.anyString()
        )).willReturn(
                new PortOnePaymentGateway.CancellationDetails("REQUESTED")
        );

        try {
            var refund = executor.submit(() ->
                    refundService.refund(
                            fixture.paymentId(),
                            fixture.organizationId(),
                            fixture.userId(),
                            "동시 환불 테스트"
                    )
            );

            // 포트원 조회에 도달했다면 환불 준비 트랜잭션은 종료됐다.
            assertThat(refundPrepared.await(15, TimeUnit.SECONDS))
                    .isTrue();

            assertThatThrownBy(() ->
                    tx.executeWithoutResult(status ->
                            accessService.beginBusinessMutation(
                                    fixture.organizationId()
                            )
                    )
            ).isInstanceOfSatisfying(ApiException.class, error ->
                    assertThat(error.getErrorCode())
                            .isEqualTo(ErrorCode.SUBSCRIPTION_REQUIRED)
            );

            releaseGateway.countDown();
            refund.get(20, TimeUnit.SECONDS);

            assertThat(paymentRepository.findById(fixture.paymentId())
                    .orElseThrow().getStatus())
                    .isEqualTo(PaymentStatus.REFUND_PENDING);
        } finally {
            releaseGateway.countDown();
            executor.shutdownNow();
        }
    }

    // 각 테스트마다 독립적인 조직·구독·결제를 생성하고 커밋한다.
    private Fixture createFixture() {
        return tx.execute(status -> {
            String suffix = UUID.randomUUID().toString();

            Organization org = organizationRepository.save(
                    new Organization("refund-race-" + suffix)
            );

            User user = userRepository.save(new User(
                    null,
                    "refund-race-" + suffix,
                    "test-password",
                    "환불 테스트 사용자",
                    org,
                    UserStatus.ACTIVE
            ));

            ReturnSubscriptionFixture.create(
                    em, org.getId(), user.getId()
            );
            em.flush();

            Subscription subscription = subscriptionRepository
                    .findFirstByOrganization_IdOrderByIdDesc(org.getId())
                    .orElseThrow();

            Payment payment = paymentRepository
                    .findFirstBySubscription_IdOrderByIdDesc(
                            subscription.getId()
                    )
                    .orElseThrow();

            return new Fixture(
                    org.getId(),
                    user.getId(),
                    payment.getId(),
                    payment.getPaymentId(),
                    payment.getAmount(),
                    payment.getPaidAt()
            );
        });
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("동시성 테스트 대기 시간 초과");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private record Fixture(
            Long organizationId,
            Long userId,
            Long paymentId,
            String portOnePaymentId,
            BigDecimal amount,
            LocalDateTime paidAt
    ) {
    }
}
