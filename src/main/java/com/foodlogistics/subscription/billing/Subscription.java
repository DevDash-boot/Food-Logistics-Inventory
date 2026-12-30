package com.foodlogistics.subscription.billing;

import com.foodlogistics.account.organization.Organization;
import com.foodlogistics.subscription.plan.SubscriptionPlan;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Getter
@Entity
@Table(name = "subscription_tb")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Subscription {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_id", nullable = false)
    private SubscriptionPlan plan;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "billing_key_id", nullable = false)
    private BillingKey billingKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SubscriptionStatus status;

    @Column(name = "current_period_start")
    private LocalDateTime currentPeriodStart;

    @Column(name = "current_period_end")
    private LocalDateTime currentPeriodEnd;

    @Column(name = "next_billing_at")
    private LocalDateTime nextBillingAt;

    @Column(name = "cancel_requested_at")
    private LocalDateTime cancelRequestedAt;

    @Column(name = "last_business_mutation_at")
    private LocalDateTime lastBusinessMutationAt;

    @Column(nullable = false)
    private int retryCount = 0;

    private Subscription(Organization organization, SubscriptionPlan plan, BillingKey billingKey) {
        this.organization = organization;
        this.plan = plan;
        this.billingKey = billingKey;
        this.status = SubscriptionStatus.PENDING;
    }

    public static Subscription create(Organization organization, SubscriptionPlan plan, BillingKey billingKey) {
        if (organization == null || plan == null || billingKey == null) {
            throw new IllegalArgumentException("조직, 플랜, 결제수단은 필수입니다");
        }
        return new Subscription(organization, plan, billingKey);
    }

    public void activate(LocalDateTime paidAt) {
        if (status != SubscriptionStatus.PENDING) {
            throw new IllegalStateException("결제 대기 중인 구독만 활성화할 수 있습니다");
        }
        if (paidAt == null) {
            throw new IllegalArgumentException("결제 시각은 필수입니다");
        }

        this.status = SubscriptionStatus.ACTIVE;
        this.currentPeriodStart = paidAt;
        this.currentPeriodEnd = paidAt.plusMonths(1);
        this.nextBillingAt = this.currentPeriodEnd;
    }

    public void recordBusinessMutation(LocalDateTime occurredAt) {
        if (occurredAt == null) {
            throw new IllegalArgumentException("업무 변경 시각은 필수입니다");
        }
        if (lastBusinessMutationAt == null || occurredAt.isAfter(lastBusinessMutationAt)) {
            this.lastBusinessMutationAt = occurredAt;
        }
    }

    public void requestCancellation(LocalDateTime requestedAt) {
        if (status != SubscriptionStatus.ACTIVE) {
            throw new IllegalStateException("활성 구독만 해지 요청할 수 있습니다");
        }
        if (requestedAt == null) {
            throw new IllegalArgumentException("해지 요청 시각은 필수입니다");
        }
        this.status = SubscriptionStatus.CANCEL_SCHEDULED;
        this.cancelRequestedAt = requestedAt;
    }

    public void resumeCancellation(LocalDateTime resumedAt) {
        if (status != SubscriptionStatus.CANCEL_SCHEDULED) {
            throw new IllegalStateException("해지 예약 상태인 구독만 철회할 수 있습니다");
        }
        if (resumedAt == null) {
            throw new IllegalArgumentException("해지 철회 시각은 필수입니다");
        }
        if (currentPeriodEnd == null || !resumedAt.isBefore(currentPeriodEnd)) {
            throw new IllegalStateException("이용 기간 종료 전까지만 해지를 철회할 수 있습니다");
        }
        this.status = SubscriptionStatus.ACTIVE;
        this.cancelRequestedAt = null;
    }

    public void markPastDue(LocalDateTime nextRetryAt) {
        if (status != SubscriptionStatus.ACTIVE) {
            throw new IllegalStateException("활성 구독만 갱신 실패 처리할 수 있습니다");
        }
        if (nextRetryAt == null) {
            throw new IllegalArgumentException("다음 재시도 시각은 필수입니다");
        }
        this.status = SubscriptionStatus.PAST_DUE;
        this.retryCount = 0;
        this.nextBillingAt = nextRetryAt;
    }

    public void recordRenewalRetryFailure(LocalDateTime nextRetryAt, int maxRetries) {
        if (status != SubscriptionStatus.PAST_DUE) {
            throw new IllegalStateException("갱신 유예 상태인 구독만 재시도 실패 처리할 수 있습니다");
        }
        if (maxRetries <= 0) {
            throw new IllegalArgumentException("최대 재시도 횟수는 0보다 커야 합니다");
        }
        this.retryCount++;

        if (retryCount >= maxRetries) {
            this.status = SubscriptionStatus.CANCELLED;
            this.nextBillingAt = null;
            return;
        }
        if (nextRetryAt == null) {
            throw new IllegalArgumentException("다음 재시도 시각은 필수입니다");
        }
        this.nextBillingAt = nextRetryAt;
    }

    public void completeRenewal(LocalDateTime paidAt) {
        boolean cancelScheduled = status == SubscriptionStatus.CANCEL_SCHEDULED;
        if (status != SubscriptionStatus.ACTIVE && status != SubscriptionStatus.PAST_DUE && !cancelScheduled) {
            throw new IllegalStateException("갱신 가능한 구독 상태가 아닙니다");
        }
        if (paidAt == null) {
            throw new IllegalArgumentException("결제 시각은 필수입니다");
        }

        // 해지 예약은 유지하고 결제한 이용 기간만 연장
        if (!cancelScheduled) {
            this.status = SubscriptionStatus.ACTIVE;
        }
        this.currentPeriodStart = paidAt;
        this.currentPeriodEnd = paidAt.plusMonths(1);
        this.nextBillingAt = this.currentPeriodEnd;
        this.retryCount = 0;
    }

    public void cancelAtPeriodEnd(LocalDateTime now) {
        if (status != SubscriptionStatus.CANCEL_SCHEDULED) {
            throw new IllegalStateException("해지 예약 상태인 구독만 종료할 수 있습니다");
        }
        if (now == null) {
            throw new IllegalArgumentException("현재 시각은 필수입니다");
        }
        if (currentPeriodEnd == null || now.isBefore(currentPeriodEnd)) {
            throw new IllegalStateException("이용 기간이 끝나기 전에는 구독을 종료할 수 없습니다");
        }

        this.status = SubscriptionStatus.CANCELLED;
        this.nextBillingAt = null;
    }

    // 첫 결제 대기 중인 구독의 결제수단을 변경한다.
    // 호출하는 서비스에서 기존 결제가 FAILED인지 확인해야 한다.
    public void changePendingBillingKey(BillingKey billingKey) {
        if (status != SubscriptionStatus.PENDING) {
            throw new IllegalStateException(
                    "결제 대기 중인 구독만 결제수단을 변경할 수 있습니다"
            );
        }

        if (billingKey == null
                || !billingKey.getOrganization().getId()
                .equals(organization.getId())
                || billingKey.getStatus() != BillingKeyStatus.ACTIVE) {
            throw new IllegalArgumentException("사용할 수 없는 결제수단입니다");
        }

        this.billingKey = billingKey;
    }

    // 갱신 실패 상태인 구독의 결제수단을 변경한다.
    public void changePastDueBillingKey(BillingKey billingKey) {
        if (status != SubscriptionStatus.PAST_DUE) {
            throw new IllegalStateException(
                    "갱신 실패 상태인 구독만 결제수단을 변경할 수 있습니다"
            );
        }

        if (billingKey == null
                || !billingKey.getOrganization().getId()
                .equals(organization.getId())
                || billingKey.getStatus() != BillingKeyStatus.ACTIVE) {
            throw new IllegalArgumentException("사용할 수 없는 결제수단입니다");
        }

        this.billingKey = billingKey;
    }

    public void cancelByRefund() {
        // 환불 대기 중 종료된 구독
        if (status == SubscriptionStatus.CANCELLED) {
            return;
        }

        if (status != SubscriptionStatus.ACTIVE && status != SubscriptionStatus.CANCEL_SCHEDULED) {
            throw new IllegalStateException("활성 또는 해지 예약 상태인 구독만 환불 취소할 수 있습니다");
        }

        this.status = SubscriptionStatus.CANCELLED;
        this.nextBillingAt = null;
    }
}
