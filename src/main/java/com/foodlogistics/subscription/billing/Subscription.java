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
}
