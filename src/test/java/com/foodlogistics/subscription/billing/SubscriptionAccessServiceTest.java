package com.foodlogistics.subscription.billing;

import com.foodlogistics.common.exception.ApiException;
import com.foodlogistics.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class SubscriptionAccessServiceTest {

    @Mock
    private SubscriptionRepository subscriptionRepository;

    @Mock
    private PaymentRepository paymentRepository;

    @Spy
    private Clock clock = Clock.systemDefaultZone();

    @InjectMocks
    private SubscriptionAccessService subscriptionAccessService;

    @Test
    void activeAndCancellationScheduledSubscriptionsAllowBusinessAccess() {
        Subscription active = subscription(
                SubscriptionStatus.ACTIVE,
                LocalDateTime.now().plusDays(1)
        );

        given(subscriptionRepository
                .findFirstByOrganization_IdOrderByIdDesc(1L))
                .willReturn(Optional.of(active));

        assertThatCode(() ->
                subscriptionAccessService.assertBusinessAccess(1L)
        ).doesNotThrowAnyException();

        Subscription cancellationScheduled = subscription(
                SubscriptionStatus.CANCEL_SCHEDULED,
                LocalDateTime.now().plusDays(1)
        );

        given(subscriptionRepository
                .findFirstByOrganization_IdOrderByIdDesc(2L))
                .willReturn(Optional.of(cancellationScheduled));

        assertThatCode(() ->
                subscriptionAccessService.assertBusinessAccess(2L)
        ).doesNotThrowAnyException();
    }

    @Test
    void pastDueSubscriptionAllowsAccessDuringThreeDayGracePeriod() {
        Subscription pastDue = subscription(
                SubscriptionStatus.PAST_DUE,
                LocalDateTime.now().plusDays(2)
        );

        given(subscriptionRepository
                .findFirstByOrganization_IdOrderByIdDesc(1L))
                .willReturn(Optional.of(pastDue));

        assertThatCode(() ->
                subscriptionAccessService.assertBusinessAccess(1L)
        ).doesNotThrowAnyException();
    }

    @Test
    void pastDueSubscriptionDeniesAccessAfterGracePeriod() {
        Subscription pastDue = subscription(
                SubscriptionStatus.PAST_DUE,
                LocalDateTime.now().minusDays(4)
        );

        given(subscriptionRepository
                .findFirstByOrganization_IdOrderByIdDesc(1L))
                .willReturn(Optional.of(pastDue));

        assertSubscriptionRequired(1L);
    }

    @Test
    void missingOrCancelledSubscriptionDeniesAccess() {
        given(subscriptionRepository
                .findFirstByOrganization_IdOrderByIdDesc(1L))
                .willReturn(Optional.empty());

        assertSubscriptionRequired(1L);

        Subscription cancelled = subscription(
                SubscriptionStatus.CANCELLED,
                null
        );

        given(subscriptionRepository
                .findFirstByOrganization_IdOrderByIdDesc(2L))
                .willReturn(Optional.of(cancelled));

        assertSubscriptionRequired(2L);
    }

    @Test
    void successfulBusinessMutationRecordsLastUseTime() {
        Subscription subscription = mock(Subscription.class);

        given(subscription.getId()).willReturn(100L);

        given(subscriptionRepository
                .findFirstByOrganization_IdOrderByIdDesc(1L))
                .willReturn(Optional.of(subscription));

        given(subscriptionRepository.findByIdForUpdate(100L))
                .willReturn(Optional.of(subscription));

        subscriptionAccessService.recordBusinessMutation(1L);

        verify(subscription).recordBusinessMutation(
                org.mockito.ArgumentMatchers.any(LocalDateTime.class)
        );
    }

    @Test
    void expiredActiveSubscriptionDeniesAccess() {
        Subscription active = subscription(
                SubscriptionStatus.ACTIVE,
                LocalDateTime.now().minusDays(4)
        );

        given(subscriptionRepository
                .findFirstByOrganization_IdOrderByIdDesc(1L))
                .willReturn(Optional.of(active));

        assertSubscriptionRequired(1L);
    }

    @Test
    void expiredCancellationScheduledSubscriptionDeniesAccess() {
        Subscription scheduled = subscription(
                SubscriptionStatus.CANCEL_SCHEDULED,
                LocalDateTime.now().minusDays(1)
        );

        given(subscriptionRepository
                .findFirstByOrganization_IdOrderByIdDesc(1L))
                .willReturn(Optional.of(scheduled));

        assertSubscriptionRequired(1L);
    }

    @Test
    void refundPendingSubscriptionDeniesBusinessAccess() {
        Subscription active = subscription(
                SubscriptionStatus.ACTIVE,
                LocalDateTime.now().plusDays(1)
        );

        given(active.getId()).willReturn(100L);

        given(subscriptionRepository
                .findFirstByOrganization_IdOrderByIdDesc(1L))
                .willReturn(Optional.of(active));

        given(paymentRepository.existsBySubscription_IdAndStatus(
                100L,
                PaymentStatus.REFUND_PENDING
        )).willReturn(true);

        assertSubscriptionRequired(1L);
    }

    private Subscription subscription(
            SubscriptionStatus status,
            LocalDateTime periodEnd
    ) {
        Subscription subscription = mock(Subscription.class);

        given(subscription.getStatus()).willReturn(status);

        if (status == SubscriptionStatus.ACTIVE
                || status == SubscriptionStatus.CANCEL_SCHEDULED
                || status == SubscriptionStatus.PAST_DUE) {
            given(subscription.getCurrentPeriodEnd())
                    .willReturn(periodEnd);
        }

        return subscription;
    }

    private void assertSubscriptionRequired(Long organizationId) {
        assertThatThrownBy(() ->
                subscriptionAccessService.assertBusinessAccess(
                        organizationId
                )
        ).isInstanceOfSatisfying(ApiException.class, exception ->
                assertThat(exception.getErrorCode())
                        .isEqualTo(ErrorCode.SUBSCRIPTION_REQUIRED)
        );
    }
}